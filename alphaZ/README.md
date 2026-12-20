# Gerenciador de Pagamentos - AlphaZ - OrderFlow V1

API modular em Java e Spring Boot com PostgreSQL para pedidos e pagamentos simulados.
Inclui cadastro com JWT, catálogo, estoque, compra transacional, estorno integral e histórico.
Nenhuma operação usa dinheiro real. O roteiro completo das etapas está em ../ETAPAS-V1.txt.

## Executar no WSL com Docker

- Entre na pasta alphaZ no terminal do WSL e rode: bash scripts/setup.sh
- Suba a API e o banco: docker compose up --build --detach --wait
- Opcionalmente, crie o primeiro ADMIN: bash scripts/bootstrap-admin.sh
- Abra http://localhost:8080 no navegador para acessar o Swagger UI.
- A prontidão da API pode ser verificada em http://localhost:8080/actuator/health/readiness.

## Comandos úteis do Docker

- docker compose ps (status dos containers)
- docker compose logs --follow api (logs da API)
- docker compose stop (para os serviços mantendo os containers)
- docker compose down (remove os containers preservando o volume do banco)
- Evite docker compose down --volumes no uso comum, pois isso apaga o banco local.

## Fluxo básico de uso

- Como ADMIN, crie produto em POST /api/v1/admin/products e adicione estoque em /{id}/stock/additions.
- Como cliente, cadastre em POST /api/v1/users e faça login em POST /api/v1/auth/login.
- Envie o token Bearer no cabeçalho Authorization (ou no Swagger) e liste GET /api/v1/products.
- Compre em POST /api/v1/orders informando um UUID no cabeçalho Idempotency-Key.
- Consulte o pedido, /payment e /refunds, ou cancele em POST /api/v1/orders/{id}/cancel.

## Arquitetura e regras

- Módulos identity, inventory, order, payment e shared em um monólito com PostgreSQL.
- Valores em BRL com BigDecimal e snapshot de nome e preço preservado nos itens.
- Compra atômica com bloqueio pessimista ordenado, versão otimista e idempotência por usuário.
- JWT Bearer curto validado no banco a cada requisição, com negação por padrão.
- Erros em application/problem+json; detalhes em docs/API-V1.md e docs/PORTFOLIO.md.

## Testes

- No WSL com Docker: bash scripts/test-in-docker.sh
- Com JDK 25 e Docker local: ./mvnw clean verify
- Smoke HTTP isolado: python3 scripts/smoke-compose.py --no-build
- Testcontainers sobe um PostgreSQL descartável sem alterar o banco de desenvolvimento.
- Mais detalhes em docs/TESTING.md e docs/CONTAINERS.md.

## Stack e limites da V1

- Java 25, Spring Boot 4.2.0, PostgreSQL 18.7, springdoc 3.2.1 e Testcontainers 2.0.5.
- Actuator expõe somente status em /actuator/health/liveness e /actuator/health/readiness.
- V1 usa simulador local, moeda BRL, cancelamento integral e sem refresh token ou rate limit.
- Produção exige TLS, backup com restauração testada, gestão de segredos e monitoramento próprios.
- Backlog e revisão de segurança estão em docs/V2-BACKLOG.md e docs/SECURITY-REVIEW.md.
