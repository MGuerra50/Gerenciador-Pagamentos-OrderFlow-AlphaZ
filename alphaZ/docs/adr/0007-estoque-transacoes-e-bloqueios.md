# ADR 0007 — Estoque, transações e bloqueios de produtos

Data: 2026-12-17. Situação: aceita para a etapa 6. Evolui o protocolo de escrita do ADR 0006.

## Problema e alternativas

Uma loja não pode vender duas vezes a última unidade. Ler saldo e depois gravá-lo, sem coordenação, permite atualização perdida. Um administrador também pode enviar uma contagem antiga depois de uma reserva. Precisamos coordenar saldo, atividade e preço, pois a futura compra dependerá dos três.

Consideramos saldo na própria tabela de produtos ou tabela separada; atualização condicional SQL (`UPDATE ... WHERE saldo >= quantidade`), versionamento otimista com repetição e bloqueio pessimista. Consideramos ajuste absoluto sem precondição ou exigindo a versão consultada. `synchronized` não protege processos distintos da aplicação; locks do PostgreSQL coordenam conexões de qualquer instância que use o mesmo banco e protocolo.

## Decisão e justificativa

V4 adiciona `available_quantity INTEGER NOT NULL DEFAULT 0` e CHECK não negativo em `products`. Produtos existentes e novos começam com zero. O limite é 2.147.483.647 unidades inteiras por produto; não há unidade fracionária. Estoque e catálogo pertencem a `inventory`; uma linha contém saldo, preço, atividade e versão. Uma tabela separada permitiria concorrência mais independente, mas exigiria coordenar duas linhas sem benefício demonstrado nesta V1.

`ProductLockService.lockAll` exige transação existente (`MANDATORY`), configura `lock_timeout` local de cinco segundos, descarrega alterações pendentes (`flush`) e bloqueia os IDs individualmente em ordem textual crescente de UUID. `ProductRepository.findForUpdate` usa `PESSIMISTIC_WRITE`. O bloqueio permanece até commit/rollback da transação externa; leituras comuns continuam permitidas. Se o contexto JPA já tiver uma entidade com versão antiga, Hibernate rejeita o conflito em vez de usar seu saldo desatualizado. Não fazemos refresh silencioso nem retry. Flush preserva alterações anteriores na mesma transação, inclusive reserva seguida de devolução, e sincroniza sua versão antes da próxima consulta bloqueante.

Todo caminho de escrita de produto existente usa esse serviço: edição, desativação, adição, ajuste, reserva e devolução. `@Version` permanece como defesa para gravação de entidade antiga, mas as operações oficiais do catálogo agora também aguardam o bloqueio antes de ler/alterar. Não mudamos dependências ou versões da stack; reutilizamos JPA, Hibernate, Spring e PostgreSQL já verificados. A configuração PostgreSQL de espera é específica desse banco.

`POST /api/v1/admin/products/{productId}/stock/additions` soma quantidade positiva ao saldo atual depois do bloqueio. `PUT /api/v1/admin/products/{productId}/stock` substitui o saldo por `quantity >= 0`, exigindo `expectedVersion` igual à versão atual sob bloqueio. A versão retornada é a persistida após flush e também muda quando detalhes do catálogo são alterados. Divergência retorna 409; não basta pegar uma versão nova e repetir automaticamente uma contagem antiga. O administrador deve reconciliar a contagem com as movimentações ocorridas. `GET` retorna saldo e versão sem reservar unidades. Todas essas rotas exigem ADMIN e aceitam produto inativo, pois retirar de venda não impede conferência física/devolução.

`InventoryService`, em `inventory.api`, é o contrato interno da futura compra: `reserve(List<StockQuantity>)` e `release(List<StockQuantity>)` exigem transação do chamador. Aceitam de 1 a 100 produtos distintos e quantidades positivas. Reserva bloqueia o lote completo, revalida atividade/saldo e só então reduz unidades; retorna identificador, nome, preço unitário e quantidade por DTO, sem entidade JPA. Devolução permite inativos e soma unidades; overflow ou outra falha desfaz todo o lote. Não há endpoint público de reserva/devolução. Outro módulo não acessará repositories ou entidades de inventory.

Reserva significa reduzir o disponível dentro da transação, sem uma segunda coluna de unidades reservadas. Não é carrinho nem reserva com expiração: a etapa 9 fará reserva, pagamento local imediato e resultado na mesma transação. A etapa 10 coordenará devolução com estorno/estado do pedido. Como o estoque não conhece pedidos, ele não comprova sozinho a origem de uma devolução; essa responsabilidade e a prevenção de devolução dupla pertencem à orquestração autorizada.

## Casos comerciais, adversidades e garantias

- Recebimento de mercadorias: dois incrementos concorrentes acumulam ambos os valores, sem substituir o saldo lido por outra transação.
- Inventário físico: ajuste absoluto com versão antiga é recusado, mesmo se aguardou uma reserva terminar.
- Dois compradores na última unidade: um reserva; o outro espera, relê zero e recebe conflito. Falha posterior no fluxo externo desfaz a reserva.
- Produto retirado de venda durante a disputa: quem adquirir o bloqueio depois da desativação revalida a atividade e não reserva. Se a compra bloqueou antes, a desativação espera seu resultado.
- Lote com falta de unidades ou falha posterior: nenhuma redução parcial permanece após rollback. Devolução com overflow também desfaz unidades já somadas no lote.
- Edição de nome/preço e movimentação de saldo usam a mesma coordenação; atualização de catálogo não sobrescreve uma movimentação enquanto utiliza o protocolo.
- CHECK no banco impede saldo negativo mesmo fora do controller. O inteiro limita overflow; validação de entidade soma usando `long` antes de atualizar o `int`. JSON fracionário não é truncado para inteiro.
- Espera por lock excedida ou deadlock traduzido pelo Spring: rollback e Problem Details 409, sem retry automático. O limite de cinco segundos vale para cada tentativa de adquirir lock, não para a duração total de um lote ou transação.

## Vantagens

Fluxo simples de explicar, integridade no banco, transação única reutilizável pela compra e um protocolo para todas as escritas. Funciona entre threads e instâncias que compartilham PostgreSQL. Ajuste absoluto detecta também alteração concluída antes de chegar sua requisição; apenas `@Version` interno não faria isso.

## Desvantagens e limitações

Produtos muito disputados serializam operações; até alterar uma descrição aguarda movimentação de estoque. Ordem consistente reduz deadlocks entre lotes deste protocolo, mas não elimina deadlocks com outras tabelas/SQL. A futura orquestração deve adquirir de uma vez o conjunto completo de produtos; adquirir novos lotes disjuntos em ordem diferente na mesma transação quebraria a disciplina. Flush também pode antecipar envio de alterações anteriores, sem confirmar a transação.

Não há retry automático, garantia de justiça entre transações, monitoramento de contenção, auditoria de movimentação por operador, múltiplos depósitos, reservas com vencimento ou conciliação física. O saldo disponível não identifica unidades em trânsito ou um pedido dono da reserva. Adição e devolução não são idempotentes: repetir soma novamente. A API administrativa informa isso; não repetir cegamente após perda de resposta. Compra/cancelamento deverão controlar suas próprias repetições nas etapas correspondentes.

Consulta de saldo é uma fotografia, não promessa de disponibilidade. Edição de detalhes de catálogo ainda não recebe versão do cliente: uma tela antiga pode substituir detalhes sequencialmente. Na contagem física, versão atual não significa que a contagem reflita movimentações posteriores; exige decisão operacional humana. CHECK impede negativos, mas não prova que todo saldo é comercialmente correto; SQL direto pode burlar versão, atividade e fluxo de negócio. As garantias dependem do protocolo nos caminhos autorizados.

Locks locais não resolvem integração com cobrança remota, filas ou bancos separados. Não manter chamada externa lenta sob estes locks. V2 exigirá reservas com estado, resultados financeiros desconhecidos, idempotência externa, reconciliação e outra coordenação; trocar o simulador por HTTP não será suficiente.

## Quando reconsiderar

A revisão da etapa 12 está no [ADR 0013](0013-revisao-do-protocolo-de-concorrencia.md): compara as alternativas e aprofunda testes de invariantes/espera, mantendo a estratégia. Não constitui benchmark de throughput ou latência. Medir espera, capacidade e conflitos sob carga representativa antes de alterar atualização condicional, lock otimista com retry limitado, separação do estoque, índices ou protocolo global entre tabelas. Introduzir registro de movimentações e origem única quando auditoria/reconciliação forem requisitos. Redesenhar reservas para carrinhos, expiração, depósitos ou provedor financeiro assíncrono. Rediscutir limite/tamanho de lote e timeout com dados reais; cinco segundos é uma escolha local inicial.

## Validação

`clean verify` aprovado com 111 testes, sem falhas/erros/ignorados: 77 anteriores e 34 de estoque. PostgreSQL real verificou última unidade, incrementos simultâneos, ajuste antigo após reserva, atividade e preço depois da espera, edição preservando saldo, lotes invertidos, rejeição de contexto JPA antigo, rollback de lote/compra, reserva seguida de devolução, limites, permissões e timeout de lock retornando 409. Os testes de disputa consultam `pg_blocking_pids` para confirmar que a segunda transação aguardou no banco; não se baseiam apenas em disparar duas threads.

JAR em HTTP real: saldo inicial zero; incrementos simultâneos de dois e três resultaram em cinco, versão dois; ajuste antigo 409, ajuste com versão atual 200, quantidade fracionária 400 e cliente tentando movimentar 403. OpenAPI documentou os contratos. V4 aplicada em `public`; os schemas temporários foram removidos e o PostgreSQL parado com volume preservado. Não restaram produtos ou administradores de validação no desenvolvimento. Evidências locais e comandos no README.

Referências: [locks no Spring Data JPA](https://docs.spring.io/spring-data/jpa/reference/jpa/locking.html), [locks e deadlocks no PostgreSQL 18](https://www.postgresql.org/docs/18/explicit-locking.html), [lock_timeout](https://www.postgresql.org/docs/18/runtime-config-client.html) e [propagação de transações no Spring](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-propagation.html).
