# OrderFlow — V1

API de pedidos e pagamentos simulados para portfólio, revisão e aprendizado de backend. Monólito modular em Java/Spring Boot com PostgreSQL: cadastro e JWT, catálogo, estoque, compra transacional, cancelamento com estorno integral e histórico por pedido. Nenhuma operação movimenta dinheiro real.

O roteiro incremental e o resultado de cada etapa estão em [ETAPAS-V1.txt](../ETAPAS-V1.txt).

## Executar com Docker

No PowerShell, com Docker no Ubuntu/WSL, a partir de `alphaZ`:

```powershell
wsl -d Ubuntu -- bash scripts/setup.sh
wsl -d Ubuntu -- docker compose up --build --detach --wait
```

Em Linux/macOS com Docker acessível:

```bash
bash scripts/setup.sh
docker compose up --build --detach --wait
```

Com JDK 25 e Docker nativo no PowerShell, prepare com `java scripts/PrepareLocal.java` e use `docker compose up --build --detach --wait`.

Abra [Swagger UI](http://localhost:8080/swagger-ui/index.html). Readiness: `/actuator/health/readiness`. O primeiro build baixa imagens/dependências. `API_PORT` altera a porta publicada da API; PostgreSQL fica em localhost:5433 por padrão. As portas são locais, em 127.0.0.1.

O helper gera senha aleatória em `.env` e chaves em `.secrets`, sem exibir segredos nem sobrescrever conteúdo existente. Configuração/permissões, Docker sem JDK no host e detalhes de rede estão no [guia de containers](docs/CONTAINERS.md).

O cadastro público cria CUSTOMER. Para provisionar o primeiro ADMIN no WSL:

```powershell
wsl -d Ubuntu -- bash scripts/bootstrap-admin.sh
```

O script solicita a senha sem exibi-la. Não há administrador padrão. Com Docker nativo no PowerShell, consulte o procedimento equivalente no guia. O provisionamento não promove clientes nem redefine senha silenciosamente.

```bash
docker compose logs --follow api
docker compose stop
docker compose up --detach --wait
docker compose down
```

`stop`/`down` preservam o volume do banco; `down --volumes` apaga dados e não faz parte da parada normal. Volume não substitui backup. Alterar a senha em `.env` não muda a senha de um banco já inicializado.

## Fluxo para experimentar

1. ADMIN cadastra produto e adiciona unidades pelas rotas `/api/v1/admin/products` e `/{id}/stock/additions`.
2. Cliente cadastra em `POST /api/v1/users` e autentica em `POST /api/v1/auth/login`.
3. Informe `accessToken` em Authorize no Swagger e consulte `GET /api/v1/products`.
4. Compre em `POST /api/v1/orders`, informando produtos/quantidades e um UUID no header `Idempotency-Key`.
5. Consulte o pedido pelo `Location` e seu financeiro em `/{id}/payment` e `/{id}/refunds`.
6. Cancele em `POST /api/v1/orders/{id}/cancel`; consulte o estado atual novamente.

Exemplos completos, filtros, status e comportamento adverso estão no [guia da API](docs/API-V1.md). Substitua os UUIDs dos exemplos por produtos reais criados no ambiente.

201 na compra também pode conter pagamento recusado e pedido cancelado. 200 no cancelamento indica solicitação processada: confira o resultado do estorno. Uma recusa comercial é persistida, sem virar erro inesperado.

## Arquitetura e decisões

```mermaid
flowchart LR
    User[Cliente ou ADMIN] --> API
    subgraph API[Uma aplicação Spring Boot]
        Identity[identity: cadastro e acesso]
        Orders[order: compra e cancelamento]
        Inventory[inventory: catálogo e estoque]
        Payment[payment: registros e simulador]
        Orders -->|inventory.api| Inventory
        Orders -->|payment.api| Payment
    end
    Identity --> DB[(PostgreSQL)]
    Orders --> DB
    Inventory --> DB
    Payment --> DB
```

Cada módulo possui suas camadas e persistência. `order` orquestra os contratos públicos de estoque/financeiro; não acessa repositories ou entidades alheios. `shared` contém infraestrutura comum, sem depender dos domínios. [Índice de decisões e apresentação](docs/PORTFOLIO.md).

- **Dinheiro:** BigDecimal/NUMERIC, BRL e precisão explícita. Nome/preço dos itens são snapshots, preservados após mudança no catálogo.
- **Concorrência:** bloqueio pessimista do conjunto completo de produtos em ordem textual de UUID, seguido de revalidação. @Version complementa a proteção; ajuste absoluto exige expectedVersion. Locks duram até o commit/rollback externo. Cinco segundos limitam cada aquisição, não a requisição inteira.
- **Atomicidade local:** pedido, estoque, pagamento simulado e recibo ficam na mesma transação. Recusa é resultado; falha inesperada faz rollback. Isso não desfaz cobrança em um provedor remoto.
- **Idempotência:** chave por usuário/compra, PK e INSERT ON CONFLICT no PostgreSQL. Mesma chave/conteúdo retorna recibo original; conteúdo diferente dá 409. A ordem dos itens não muda o conteúdo. Outra chave pode criar outra compra.
- **Retenção:** sem TTL/limpeza automática. Apagar a chave remove a proteção. Replay permanece original após cancelamento; GET informa o estado atual.
- **Consultas:** filtros aplicados antes de paginar, tamanho máximo 100, ordenação permitida e isolamento por titular. Projeções financeiras evitam carregar entidades completas; offset não garante fotografia imutável.
- **Acesso:** JWT Bearer curto, com estado/perfil atual no banco por requisição; cadastro só CUSTOMER e rotas administrativas exigem ADMIN. Negação por padrão. BCrypt pelo encoder do Spring; senha/hash não saem nos DTOs.

Erros usam `application/problem+json`, com title/status/detail e extensões de validação quando aplicáveis. `type`/`instance` podem ser omitidos. Texto de detail não é código estável de negócio. Documentação e testes comparam os contratos, sem substituir as regras do Security/services.

## Testar

Com JDK 25 e Docker acessível pela JVM, sem preparar `.env`, chaves ou banco:

```powershell
.\mvnw.cmd clean verify
```

Em Linux/macOS: `bash mvnw clean verify`. No Windows com Docker apenas no WSL:

```powershell
wsl -d Ubuntu -- bash scripts/test-in-docker.sh
```

Testcontainers cria PostgreSQL descartável, com porta/credenciais dinâmicas. As classes usam schemas próprios. Sem Docker, a integração falha; não há fallback para desenvolvimento. [Estratégia e seleção de testes](docs/TESTING.md).

Para a demonstração isolada com HTTP real, use Python 3, Docker e JDK 25; no WSL sem Java, o helper Bash prepara as credenciais pela imagem Maven:

```bash
docker build --tag orderflow-api:local .
python3 scripts/smoke-compose.py --no-build
```

No PowerShell/WSL, prefixe os comandos com `wsl -d Ubuntu --`. O smoke usa projeto/volume/portas próprios, verifica compra/replay/cancelamento, recria containers, interrompe/retoma seu banco e limpa somente os recursos temporários. Dados de desenvolvimento são preservados.

## Stack e automação

Java 25, Spring Boot 4.2.0, Maven Wrapper 3.10.2, PostgreSQL 18.7, springdoc 3.2.1 e Testcontainers 2.0.5 (test). Actuator fornece prontidão com banco e liveness sem banco, expondo só status. Hibernate/Flyway/driver e demais bibliotecas seguem o BOM do Boot; não há versões próprias para esses componentes.

[GitHub Actions](../.github/workflows/verify.yml) prepara Temurin 25, executa testes, constrói a imagem e roda o smoke. Usa actions oficiais fixadas por commit, permissões de leitura e credenciais temporárias. Não publica imagem nem faz deploy. A configuração é local; nenhuma execução remota/push foi feita pelo agente.

Para rodar a API fora do Docker, mantenha somente o banco com `docker compose up --detach --wait postgres`, prepare ambiente/chaves e execute `java -jar target/orderflow-0.0.1-SNAPSHOT.jar` após o build. Dentro do container, o banco é `postgres:5432`; no host é `localhost:5433`. Detalhes no guia de containers.

## Garantias verificadas e limites

**Validação final em 2026-12-20:** clean verify em cópia Linux sem .env/chaves/banco locais passou com **283 testes**, sem falhas, erros ou ignorados. Build Docker e smoke HTTP também passaram: compra/replay/cancelamento, dados preservados após recriar containers e readiness 503 durante queda do banco, seguido de recuperação; liveness permaneceu 200. Runtime JRE Temurin 25.0.5.1 conferido com UID 10001 e sem Maven/javac/segredos ou dependências test. Recursos temporários foram limpos e o volume de desenvolvimento preservado.

Workflow/sintaxe de scripts, 26 documentos/links e 176 arquivos versionáveis foram conferidos; não foram encontrados .env/PEM privado ou segredos locais conhecidos. GitHub Actions não foi executado remotamente. Logs locais em .maven-cache/stage15-clean-build.log, stage16-image-build.log, stage16-compose-smoke.log, stage17-delivery-check.log e stage17-runtime-check.log; relatórios finais em target/surefire-reports. [Histórico das etapas 1–14](docs/VALIDATION-HISTORY.md), [revisão de segurança](docs/SECURITY-REVIEW.md) e ADRs registram evidências/limites.

A V1 não é operação comercial completa: simulador local, cancelamento integral, uma moeda, ausência de regras fiscais/entrega, conciliação externa, reserva com prazo e auditoria inviolável. Não há rate limit, recuperação/verificação de e-mail, refresh/revogação individual ou rotação automática de chaves. Operação de produção exige TLS, backup/restauração, gestão de segredos, privilégios e monitoramento próprios.

Essas limitações orientam o [backlog V2](docs/V2-BACKLOG.md). Microsserviços, Kafka e Redis só serão considerados se resolverem um problema demonstrado; não fazem parte da V1.
