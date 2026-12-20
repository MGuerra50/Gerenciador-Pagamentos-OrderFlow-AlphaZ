# ADR 0013 — Revisão do protocolo de concorrência

Data: 2026-12-19. Situação: aceita para a etapa 12. Complementa os ADRs 0007, 0010 e 0011.

## Problema

As garantias de concorrência precisam valer para a operação comercial inteira: vários produtos, preço/atividade alterados pela administração, compra disputando unidades devolvidas, timeout depois de adquirir parte dos locks e falha posterior ao pagamento simulado. Disparar duas threads sem confirmar a disputa no banco é evidência insuficiente. Também precisamos distinguir deadlock, espera normal, versão antiga e insuficiência de saldo.

## Alternativas consideradas

1. Manter bloqueio pessimista antes de validar e alterar o lote. É simples para coordenar preço, atividade e saldo, mas serializa escritas nos produtos disputados e mantém conexões ocupadas durante a espera.
2. Usar somente @Version, com leitura sem bloqueio prévio. Uma transação que gravar a versão antiga falha; outra já pode ter reservado o mesmo saldo em memória. É uma alternativa para baixa contenção e conflitos raros, mas exige descartar o trabalho perdedor. Não se deve executar efeito financeiro externo antes de resolver o conflito. Um retry exigiria nova transação, releitura e política limitada, não repetição automática indiscriminada.
3. Atualização condicional atômica, por exemplo UPDATE products SET available_quantity = available_quantity - 1, version = version + 1 WHERE id = ? AND active = true AND available_quantity >= 1. Uma linha afetada significa sucesso; zero significa que a condição não foi satisfeita, não necessariamente produto inexistente. O UPDATE também adquire lock e pode esperar: não é uma estratégia sem bloqueios. Pode reduzir viagens ao banco para decrementos simples, mas precisa preservar versão, datas, snapshots de preço/nome, interpretação das falhas e rollback/ordem do lote. SQL direto também pode deixar entidades no contexto JPA desatualizadas.
4. SERIALIZABLE com repetição de transações abortadas. Oferece garantias adicionais contra anomalias, com possíveis abortos e necessidade de política de retry. O problema conhecido da V1 é resolvido por coordenação explícita das linhas; não há requisito demonstrado que justifique mudar globalmente o isolamento.
5. synchronized, lock em memória, Redis ou fila. Lock em memória não coordena JVMs diferentes. Coordenação distribuída/serialização por fila acrescentaria operação e modos de falha sem necessidade demonstrada no monólito com PostgreSQL único. Redis, Kafka e microsserviços permanecem fora desta etapa.

## Decisão e justificativa

Manter a implementação de produção: READ_COMMITTED na compra/cancelamento; PESSIMISTIC_WRITE nas linhas relevantes; @Version como defesa complementar; restrições no banco; limite local de espera e ausência de retry automático. Não mudar bibliotecas, versões, schema ou endpoints para apenas demonstrar outra tecnologia. Java 25, Spring Boot 4.2.0 e dependências gerenciadas do pom permanecem; as APIs adicionadas são somente de teste e já pertencem à stack existente.

ProductLockService.lockAll recebe o conjunto completo de produtos da operação, ordena UUIDs pela representação textual e bloqueia cada linha na mesma ordem. Toda escrita oficial em um produto existente — catálogo, adição/ajuste, reserva/devolução — segue esse protocolo. Não adquirir um segundo lote em ordem incompatível na mesma transação nem introduzir caminhos que gravem produtos antes de solicitar o conjunto completo. O flush anterior ao lock pode enviar outras alterações já pendentes: ele não torna qualquer fluxo arbitrário seguro e não é commit.

Compra reivindica a chave idempotente, bloqueia os produtos, revalida o lote e cria seu novo pedido/pagamento na mesma transação. Cancelamento bloqueia o pedido existente, revalida estado, bloqueia pagamento, registra o resultado do estorno e devolve o lote de produtos ordenado. A compra insere um pedido novo; não adquire o lock de um pedido antigo em ordem inversa ao cancelamento. Locks implícitos de FKs/índices e futuros fluxos ainda precisam de revisão: não existe prova de ausência global de deadlock.

Os serviços internos MANDATORY participam da transação do chamador; REQUIRED também pode participar de uma transação externa. Retornar de um método interno ou chamar flush não libera seus locks. Commit/rollback do limite externo efetiva/desfaz as alterações e libera os bloqueios. Leituras comuns em outra conexão continuam vendo a versão confirmada anterior, sem observar a reserva ou devolução ainda não confirmada. Alterar um produto independente não precisa aguardar o lock de outro produto.

lock_timeout de cinco segundos limita cada aquisição de lock no banco, não a duração total da transação, do lote, da requisição ou da espera por conexão no pool. Não há garantia de ordem justa dos compradores. Timeout/deadlock encerram a transação local; o tratamento existente retorna conflito 409 quando a exceção traduzida chega à API. Não capturar o erro e continuar gravando dentro da mesma transação abortada. Para uma nova tentativa da compra, reconciliar resultado e manter chave/conteúdo conforme o contrato de idempotência. Etapa 13 aprofunda esse contrato.

## Casos comerciais, adversidades e garantias

- Dois carrinhos contêm os mesmos produtos em ordem inversa. Ordenamos o conjunto de locks; o segundo aguarda e revalida o lote completo, sem cobrar quando falta saldo.
- Oito compras distintas disputam três unidades de um produto e cinco de outro. O cenário deve produzir três compras aprovadas, cinco conflitos, três pagamentos e saldos zero/dois, sem pedidos parciais.
- A compra bloqueia o primeiro produto e excede a espera no segundo. Rollback remove a chave e os registros comerciais, libera o primeiro lock e permite novas movimentações; a tentativa não chega ao processador.
- O cancelamento já simulou estorno e bloqueou o primeiro produto, mas excede a espera no segundo. Rollback remove o estorno local e mantém pedido/saldo anteriores. Uma nova tentativa pode processar de novo o simulador; isso não seria seguro para um provedor externo sem outro protocolo.
- Compra aguarda um cancelamento devolver dois produtos. Se o cancelamento confirmar, a compra usa o novo saldo; se ele fizer rollback, a compra encontra o saldo anterior e é recusada. A devolução incompleta não fica visível.
- SQL deliberadamente fora da disciplina adquire produtos em ordem inversa. O PostgreSQL detecta o ciclo, aborta uma transação inteira com SQLSTATE 40P01 e deixa a outra prosseguir. Essa demonstração fica somente no schema de teste; não é um novo caminho de produção.
- O experimento de UPDATE condicional mostra que, após aguardar a primeira transação, o PostgreSQL reavalia a condição e a segunda não decrementa saldo zero. É um experimento do mecanismo, sem criar pedido/pagamento e sem substituir o protocolo comercial.
- Versão antiga no ajuste absoluto e conflito otimista de entidade já gerenciada continuam cobertos pelos testes de estoque anteriores; preço/atividade são revalidados após espera pelos testes anteriores de catálogo/compra.

## Vantagens, desvantagens e limites

Preservamos um protocolo já compartilhado pelos módulos, snapshots consistentes e rollback de operações com vários produtos. Os testes observam pg_blocking_pids, usam barreiras/latches e conferem estados persistidos, não apenas respostas. Não há acesso a repositories de outro módulo em produção; testes usam SQL no schema próprio para observar o banco ou construir os experimentos adversos.

O custo é contenção por produto, inclusive em edição de descrição, e ocupação de conexões até o fim da transação. Um simulador artificialmente pausado prolonga o lock, tornando esse custo visível. Os testes têm prazos para detectar falhas de coordenação e não são benchmark: oito tarefas locais não demonstram capacidade de produção, throughput máximo, latência p95/p99 nem ausência de starvation/deadlocks em todos os caminhos.

Um pagamento HTTP externo não pode ficar simplesmente no lugar do simulador dentro desta transação: demora externa prolonga os locks, e rollback no PostgreSQL não desfaz dinheiro movimentado. Locks funcionam entre conexões/instâncias que compartilham o mesmo PostgreSQL e protocolo, mas não coordenam atomicamente bancos independentes. V2 precisa definir reservas com estado/expiração, resultado financeiro desconhecido, idempotência no provedor, reconciliação e compensação segundo os requisitos comerciais.

## Quando reconsiderar

Medir duração de transações, espera por locks, deadlocks, ocupação/espera do pool, frequência de conflitos e planos SQL sob carga representativa. Se o gargalo for o decremento simples, avaliar UPDATE condicional com snapshots e integração JPA corretos. Se os conflitos forem raros e o trabalho descartável, avaliar otimismo com repetição limitada antes de qualquer efeito irreversível. Se edição de catálogo atrapalhar vendas, estudar separação de estoque e a coordenação do preço/atividade. Revisar a ordem dos locks sempre que surgir um fluxo envolvendo novas tabelas ou um novo conjunto de produtos. Não aumentar timeout/pool para esconder contenção sem medir.

## Validação

ConcurrencyIntegrationTests passou com 10 casos novos; clean verify passou com 265 testes, sem falhas, erros ou ignorados. Os casos parametrizados verificaram commit e rollback externos depois de retorno/flush internos. Os cenários de timeout do segundo produto retornaram Problem Details 409 por MockMvc e liberaram os locks anteriores; o de cancelamento desfez também o estorno local e liberou pedido/pagamento. O deadlock deliberado verificou SQLSTATE 40P01, exceção traduzida pelo Spring e handler 409; esse caso não percorre um endpoint HTTP adverso. A alternativa SQL condicional afetou uma linha na primeira transação e zero na segunda após espera. Os testes anteriores de preço/atividade, ajuste antigo e conflito otimista também passaram no build completo.

O JAR foi exercitado por HTTP com o simulador real configurado para aprovação: oito requisições de compra distintas, contendo os mesmos dois produtos em ordens alternadas, resultaram em três respostas 201 e cinco conflitos 409. Saldos iniciais três/cinco passaram para zero/dois. Seis cancelamentos concorrentes, dois por pedido, retornaram 200, compartilhando um único estorno por pedido e restaurando três/cinco. SQL confirmou três pedidos cancelados, três cobranças aprovadas, três estornos aprovados e três recibos de compra. O probe dispara requisições sobrepostas; a prova de espera específica no banco pertence aos testes instrumentados, não a uma suposição sobre o escalonamento HTTP.

Schemas temporários removidos; as sete migrações de public permaneceram válidas e o PostgreSQL foi parado com volume preservado. Evidências locais em .maven-cache/stage12-concurrency.log, stage12-build.log, stage12-http.log e stage12-http-startup.log. Probe local em .maven-cache/verify-stage12.ps1, com contas e produtos temporários, sem inserir pedidos financeiros por SQL. Nenhuma mudança no código de produção, dependências ou migrações foi necessária. As ferramentas/cache locais não são artefatos versionados.

Referências: [locks e deadlocks no PostgreSQL 18](https://www.postgresql.org/docs/18/explicit-locking.html), [READ COMMITTED e reavaliação de UPDATE](https://www.postgresql.org/docs/18/transaction-iso.html), [lock_timeout](https://www.postgresql.org/docs/18/runtime-config-client.html#GUC-LOCK-TIMEOUT) e [propagação no Spring](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-propagation.html).
