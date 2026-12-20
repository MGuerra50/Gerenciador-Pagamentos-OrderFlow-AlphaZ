# Como apresentar a V1

## Problema resolvido

Uma compra precisa usar preço/saldo reais do servidor e concluir pedido, estoque e pagamento simulado de forma coerente. Reenvio não pode cobrar novamente a mesma compra confirmada. Cancelamento não pode duplicar devolução/estorno. Cliente não pode consultar dados de outro titular. O projeto demonstra esses problemas com Java/Spring/PostgreSQL, mantendo a implementação como monólito modular.

## Demonstração curta

1. Subir Compose e mostrar readiness/Swagger.
2. ADMIN criar produto/adicionar unidades; CUSTOMER cadastrar/autenticar e comprar.
3. Reenviar mesma chave e mostrar body/Location originais e header de replay.
4. Alterar preço/desativar produto; cancelar e mostrar estorno pelo valor histórico e devolução única.
5. Comparar replay da compra com GET do pedido atual.
6. Mostrar teste da última unidade, testes concorrentes instrumentados e smoke com recriação de containers/volume.

`python3 scripts/smoke-compose.py --no-build` automatiza o fluxo isolado. Ele não é benchmark. O teste controlado com pg_blocking_pids comprova espera específica; sobrepor requests HTTP não prova por si só um escalonamento específico.

## Decisões que vale saber defender

- Monólito modular reduz operação e mantém uma transação local; módulos têm contratos explícitos para evoluir sem começar com distribuição.
- PostgreSQL real é necessário para testar locks, constraints e ON CONFLICT. H2/mock de repository não reproduzem essas garantias.
- Bloqueio pessimista coordena saldo/preço/atividade do lote, com custo de contenção. @Version protege entidades antigas; não substitui todos os cuidados da orquestração.
- INSERT ON CONFLICT arbitra a chave de compra atomicamente; SELECT inicial é otimização. Recibo persistido dá resultado estável após resposta incerta/reinício.
- Recusa comercial é resultado persistido, enquanto falha inesperada desfaz efeitos locais. Provedor externo exigiria estados/recuperação diferentes.
- DTOs/snapshots preservam histórico e limitam exposição. Projeções/filtros no banco evitam trabalho e páginas incoerentes, sem prometer performance universal.
- Docker em etapas separa compilação/runtime. Healthcheck espera prontidão, não apenas processo running. Volume preserva dados, sem substituir backup.
- CI repete testes/build/demonstração com credenciais descartáveis; configuração local não deve ser apresentada como um run remoto já concluído.

## Índice de ADRs

- [0001 — Monólito modular e contratos](adr/0001-monolito-modular-e-contratos.md)
- [0002 — Stack inicial](adr/0002-stack-inicial.md)
- [0003 — PostgreSQL, Docker e migrations](adr/0003-postgresql-docker-e-migracoes.md)
- [0004 — Cadastro e senhas](adr/0004-cadastro-e-protecao-de-senhas.md)
- [0005 — JWT e primeiro administrador](adr/0005-autenticacao-jwt-e-primeiro-administrador.md)
- [0006 — Catálogo/preços/desativação](adr/0006-catalogo-precos-e-desativacao.md)
- [0007 — Estoque e bloqueios](adr/0007-estoque-transacoes-e-bloqueios.md)
- [0008 — Pedidos e titularidade](adr/0008-pedidos-historico-e-titularidade.md)
- [0009 — Processador financeiro/simulador](adr/0009-processador-financeiro-e-simulador.md)
- [0010 — Compra e idempotência](adr/0010-compra-atomica-e-idempotencia.md)
- [0011 — Cancelamento e estorno](adr/0011-cancelamento-estorno-e-devolucao.md)
- [0012 — Consultas e histórico](adr/0012-consultas-filtros-e-historico-financeiro.md)
- [0013 — Revisão de concorrência](adr/0013-revisao-do-protocolo-de-concorrencia.md)
- [0014 — Consolidação de idempotência](adr/0014-consolidacao-da-idempotencia.md)
- [0015 — Contratos HTTP/documentação](adr/0015-contratos-http-e-documentacao.md)
- [0016 — Testcontainers/segurança](adr/0016-testcontainers-e-revisao-de-seguranca.md)
- [0017 — Container/prontidão](adr/0017-container-da-api-e-prontidao.md)
- [0018 — CI/portfólio/evolução](adr/0018-ci-portfolio-e-evolucao.md)

## Coerência com os diagramas

V1 implementa os ramos de cadastro/login, administração, compra, cancelamento e consultas. Compra disputa estoque sob transação, registra aprovação/recusa e trata replay antes de executar efeitos. Cancelamento bloqueia/revalida pedido, permite nova tentativa após recusa e devolve uma única vez após aprovação. Histórico é por pedido e autorizado, não um extrato global.

Os diagramas originais estão na pasta Fluxogramas/V1 fora deste workspace; não são necessários para executar o clone. A arquitetura atual está no Mermaid do README. A parte V2 do desenho é uma possibilidade: gateway, serviços, eventos/cache e bancos separados não existem na V1. O backlog V2 transforma essas ideias em problemas/alternativas, sem prometer que todas as tecnologias serão necessárias.

## O que não afirmar

Não afirmar dinheiro real, exactly-once externo, ausência de deadlocks, performance comercial, auditoria inviolável, microsserviços implementados ou segurança absoluta. Não chamar Compose de alta disponibilidade nem volume de backup. Descrever resultados observados e seus limites: essa explicação também faz parte do portfólio.
