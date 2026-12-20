# ADR 0014 — Consolidação da idempotência da compra

Data: 2026-12-19. Situação: aceita para a etapa 13. Complementa o ADR 0010, sem alterar schema ou protocolo de produção.

## Problema e alternativas

Uma resposta ausente não prova que a compra falhou. É preciso distinguir falha antes de confirmar, falha no commit e resultado confirmado cuja resposta não chegou ao consumidor. Também precisamos comprovar a equivalência de conteúdo e a separação por usuário durante disputas reais.

Reconsideramos memória/cache versus persistência, INSERT comum seguido de tratamento de unicidade versus ON CONFLICT, recibo reconstruído versus JSON original e retenção com TTL versus sem limpeza. Mantemos PostgreSQL, ON CONFLICT e recibo original na mesma transação de negócio. Nenhum novo framework ou versão é necessário: os mecanismos já existem na stack validada.

## Decisão e justificativa

Cada intenção de compra usa uma chave UUID. O escopo é usuário autenticado + operação de compra + chave; o usuário vem do JWT, não do corpo ou da query string. O mesmo UUID entre usuários é independente. Outra chave pode gerar outra compra legítima, mesmo com itens iguais. Nem unicidade do UUID nem assinatura do JWT substituem a seleção pelo titular.

Ordenamos produtos por UUID normalizado e comparamos produto/quantidade, não os bytes do JSON recebido. Espaços, ordem das propriedades, ordem dos itens e maiúsculas na representação do UUID não mudam o conteúdo comercial. Produtos repetidos e quantidades inválidas continuam rejeitados antes do service. Guardamos o conteúdo canônico completo, sem hash; não precisamos de algoritmo ou biblioteca adicional para comparar este conteúdo limitado.

A consulta inicial é uma otimização, não a garantia de exclusividade. A PK de purchase_requests e INSERT ON CONFLICT DO NOTHING arbitram a disputa. O concorrente espera, então lê o recibo confirmado em nova consulta READ_COMMITTED; se o primeiro fizer rollback, pode reivindicar a chave. Não tentamos continuar uma transação após erro de unicidade comum, que poderia tê-la abortado. Erros SQL não relacionados não são convertidos em replay.

Registro de chave, reserva, pedido, pagamento simulado e recibo pertencem à mesma transação. Complete significa que o JSON foi escrito na conexão corrente; não significa que houve commit. Um erro de constraint adiada no commit ainda deve remover todas essas alterações locais. O controller recebe o resultado somente depois de o proxy transacional concluir. Uma exceção/transporte perdido após commit não pode desfazer retroativamente esse resultado: reenviar deve recuperar o recibo, sem executar outra cobrança.

Primeira execução e replay retornam 201, body e Location originais, com Idempotency-Replayed false/true. A resposta usa no-store. Recusa de pagamento é resultado final persistido: o replay continua mostrando a recusa, sem tentar aprovar novamente. Cancelamento posterior não modifica o recibo de compra; GET do pedido informa seu estado atual. Evolução de DTOs precisa considerar os JSONs históricos já armazenados.

Não expirar nem apagar automaticamente chaves na V1. A garantia dura enquanto o registro existe; sua remoção por SQL permite outra compra ao reutilizar a chave. Não há endpoint de limpeza, exclusão de recibo ou recuperação automática de um registro incompleto criado fora do fluxo. Qualquer TTL futuro precisa de um contrato comercial de janela de proteção, retenção e comportamento após expiração.

## Casos comerciais e adversidades

- O cliente reenviou os mesmos itens em ordem/JSON diferentes durante o processamento: aguarda e recebe o mesmo recibo, sem segunda cobrança.
- Cinco solicitações da mesma chave disputam com conteúdos equivalentes e diferentes: uma execução, dois replays e dois conflitos de conteúdo. O recibo vencedor não é sobrescrito.
- Dois usuários usam o mesmo UUID em produtos distintos: ambos conseguem estar no processador ao mesmo tempo, sem compartilhar recibo ou chave de outro titular.
- O primeiro fluxo escreveu o recibo, mas a transação externa faz rollback: o concorrente aguardando pode criar uma compra nova, inclusive com conteúdo diferente, pois nenhuma compra anterior foi confirmada.
- Falha de constraint adiada ao commit: HTTP 500 genérico, nenhuma chave/pedido/pagamento persistido e saldo original preservado. Outra tentativa pode concluir.
- O cliente descarta uma resposta confirmada e a API reinicia: a proteção está no banco e sobrevive ao processo, conforme o probe HTTP registrado na validação.
- Alguém apaga o registro da chave por SQL privilegiado: uma segunda compra torna-se possível. É uma demonstração de limite no schema de teste, não uma funcionalidade oferecida pela API.

## Vantagens, desvantagens e limitações

O contrato sobrevive a múltiplas conexões e reinício do processo usando o mesmo banco; mantém resultado estável e protege efeitos locais na disputa. A canonicalização evita conflitos por formatação. A atomicidade permite recuperar falhas sem registros parciais.

O custo é retenção crescente e duplicação do recibo JSON, além de espera por chave/produtos durante a transação. Cinco segundos limitam cada aquisição de lock, não a requisição inteira. Não há retry automático, 202 ou endpoint público para consultar somente uma chave. Um 409 pode representar conteúdo incompatível, falta de estoque/atividade ou espera; ele não é uma autorização genérica para tentar novamente com outra chave. detail é texto humano, não código de negócio estável.

As duas chamadas ao simulador em cenários com rollback não representam duas cobranças financeiras persistidas. Um provedor remoto poderia já ter movimentado dinheiro: rollback do PostgreSQL não desfaz essa ação. Idempotência externa, resultado desconhecido, reconciliação e coordenação de reservas precisam de outro desenho na V2. Também não reconhecemos automaticamente a mesma intenção humana enviada com chaves diferentes.

## Quando reconsiderar

Requisitos de retenção/privacidade, tamanho do histórico, contratos de clientes e latência devem orientar TTL/arquivamento, resposta em andamento, códigos estáveis de conflito e versionamento de recibos. Antes de usar provedor externo, definir chave estável no provedor, estados desconhecidos, reconciliação e recuperação entre etapas. Antes de mudar isolamento ou SQL da reivindicação, repetir os testes com PostgreSQL e observar as transações concorrentes.

## Validação

PurchaseIntegrationTests passou com 40 casos, sendo seis novos da etapa 13. A falha no commit foi produzida por constraint trigger DEFERRABLE INITIALLY DEFERRED, criado e removido somente no schema aleatório de teste. O service real concluiu a montagem do recibo antes da falha; não foi mock do commit. Os cenários de disputa consultam pg_blocking_pids e conferem estoque, pedidos, pagamentos e recibos persistidos.

Build conjunto das etapas 13/14 aprovado com 277 testes, sem falhas, erros ou ignorados. O protocolo de compra e suas sete migrações não precisaram de alteração.

JAR por HTTP: cliente recebeu 201 com ResponseHeadersRead e descartou o corpo sem consumi-lo; o processo foi encerrado e reiniciado no mesmo schema, desta vez com simulador configurado para recusar novas cobranças. Mesma chave/itens recuperou o recibo APPROVED/CONFIRMED com Idempotency-Replayed true e Location original. Texto recebido foi comparado exatamente ao response_body no PostgreSQL. É uma simulação de descarte da resposta depois da confirmação, não uma prova de todos os tipos de falha de rede.

Conteúdo divergente recebeu 409; chave ausente 400. Depois do cancelamento, replay permaneceu original enquanto GET mostrou CANCELED. Uma nova chave criou compra recusada 201/DECLINED e seu replay foi idêntico, com saldo preservado. SQL confirmou somente dois pedidos, duas cobranças (uma aprovada/uma recusada), um estorno aprovado e dois recibos; não houve compra extra nos reenvios.

Schema temporário removido, nenhum schema de teste restante e PostgreSQL parado com volume preservado. Evidências locais: .maven-cache/stage13-purchase.log, stage13-14-build.log, stage13-14-http.log, stage13-14-first-startup.log e stage13-14-restarted-startup.log. Probe em .maven-cache/verify-stage13-14.ps1, com contas/produto temporários, fora dos artefatos versionados.

Referências: [INSERT ON CONFLICT](https://www.postgresql.org/docs/18/sql-insert.html), [isolamento READ COMMITTED](https://www.postgresql.org/docs/18/transaction-iso.html) e [transações no Spring](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-propagation.html).
