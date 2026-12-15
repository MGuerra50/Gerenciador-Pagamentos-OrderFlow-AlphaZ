# OrderFlow

API de pedidos e pagamentos simulados para aprendizado e portfólio. A V1 será um monólito modular em Spring Boot com PostgreSQL. O roteiro completo está em [ETAPAS-V1.txt](../ETAPAS-V1.txt).

## Base atual — etapa 3

Java 25, Spring Boot 4.2.0 e Maven 3.10.2 pelo Wrapper. O ambiente verificado usa Oracle JDK 25.0.2. As bibliotecas de produção e teste usam as versões gerenciadas pelo Spring Boot.

Dependências atuais: Web MVC para HTTP/JSON, DevTools, Web MVC Test, JPA/Hibernate, driver PostgreSQL, Flyway, Bean Validation, Spring Security Crypto e springdoc-openapi. Cadastro de clientes está implementado. JWT e autorização serão adicionados na etapa 4; não há administrador criado automaticamente.

Persistência verificada com PostgreSQL 18.7, Hibernate 7.4.15.Final, Flyway 12.11.0 e driver JDBC 42.7.14, sem sobrescrever versões gerenciadas pelo Boot. O Docker Engine 29.1.3 e o Compose 5.0.0 já estão disponíveis no Ubuntu/WSL desta máquina.

## Executar no PowerShell

Abra o terminal em `alphaZ`, com JDK 25 disponível no `PATH` ou em `JAVA_HOME`.

O `.env` local desta máquina já foi criado com senha aleatória. Em outro clone, prepare o arquivo e substitua a senha de exemplo antes de iniciar o banco:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

O Compose e o Spring leem esse arquivo. Use valores simples, sem aspas, comandos de shell, barras invertidas ou referências a outras variáveis; a senha gerada usa caracteres hexadecimais. Variáveis de ambiente do processo têm precedência sobre os valores locais. O arquivo `.env` é ignorado pelo Git; `.env.example` pode ser versionado.

No primeiro terminal, mantenha o banco em execução pelo Docker do WSL:

```powershell
wsl -d Ubuntu -- docker compose up
```

Mantenha esse terminal aberto durante o uso. O encaminhamento de portas do WSL permite que a aplicação Windows use `localhost:5433`. Se você já tem Docker acessível diretamente pelo seu terminal, use `docker compose up -d --wait` e mantenha o engine ativo; não é necessário instalar outro Docker para seguir este projeto.

No segundo terminal, também em `alphaZ`:

```powershell
java -version
javac -version
.\mvnw.cmd -v
.\mvnw.cmd clean verify
.\mvnw.cmd spring-boot:run
```

O Wrapper baixa a versão fixada do Maven; não é necessário instalar Maven separadamente. O primeiro build precisa de internet. Encerre a execução com `Ctrl+C`.

Para executar o JAR gerado pelo build:

```powershell
java -jar .\target\orderflow-0.0.1-SNAPSHOT.jar
```

O servidor usa a porta 8080 por padrão. Cadastro está em `POST /api/v1/users`; `/` continua retornando 404. Se a porta estiver ocupada, execute o JAR com `--server.port=8081` e ajuste as URLs dos exemplos.

O build exige PostgreSQL ativo e as credenciais locais. `connectsToPostgres` verifica conexão, produto e schema `orderflow_test`. Os testes mutáveis de cadastro usam um schema aleatório próprio, verificam seu nome antes de limpar usuários e o removem ao final. Exercitam HTTP com MockMvc, regras e persistência real, incluindo concorrência. Ainda compartilham servidor/usuário com desenvolvimento; uma interrupção pode deixar um schema temporário. Testcontainers está previsto para automatizar provisionamento e descarte. A validação por socket HTTP do JAR também foi realizada separadamente.

O Mockito já vem pelo starter de testes. O Maven Dependency Plugin localiza seu JAR e o Surefire inicia a JVM dos testes com esse agente, evitando o carregamento dinâmico que apresentou erro neste ambiente. A configuração vale para testes executados pelo Maven; uma IDE que use seu próprio executor precisará de configuração equivalente se apresentar o mesmo problema.

Durante a validação pelo agente, o cache do Maven foi isolado em `.maven-cache`, ignorado pelo Git, para respeitar as permissões do ambiente. Esse isolamento é opcional; os comandos acima usam o cache padrão do usuário. Para reutilizar o cache isolado nesta máquina:

```powershell
$env:MAVEN_USER_HOME = Join-Path $PWD '.maven-cache'
.\mvnw.cmd "-Dmaven.repo.local=$PWD\.maven-cache\repository" clean verify
```

Nesta máquina, o primeiro download também apresentou erro de confiança TLS (`PKIX`). O build foi validado usando os certificados já confiáveis do Windows apenas no processo do Maven. Se esse erro ocorrer no seu terminal Windows, antes do comando Maven use:

```powershell
$env:MAVEN_OPTS = "$env:MAVEN_OPTS -Djavax.net.ssl.trustStoreType=Windows-ROOT -Djavax.net.ssl.trustStore=NONE"
```

Isso mantém a verificação dos certificados ativa e não altera o JDK instalado. A opção é específica deste ambiente Windows e não pertence à configuração portátil do projeto.

## Organização e contratos

O pacote raiz é `com.alphaz.orderflow`. Os módulos serão criados à medida que houver código real: `identity`, `inventory`, `order` e `payment`. Cada um conterá suas próprias camadas. As regras de comunicação e os contratos HTTP iniciais estão no [ADR 0001](docs/adr/0001-monolito-modular-e-contratos.md).

As escolhas de versões e dependências estão no [ADR 0002](docs/adr/0002-stack-inicial.md). Decisões serão revisitadas diante de requisitos e evidências, preservando o histórico nos ADRs.

Persistência e ambiente local estão no [ADR 0003](docs/adr/0003-postgresql-docker-e-migracoes.md); cadastro, unicidade e hash de senha no [ADR 0004](docs/adr/0004-cadastro-e-protecao-de-senhas.md). Concorrência de estoque, idempotência de compra e simulação financeira serão implementadas nas etapas planejadas. Esta base não representa um sistema comercial pronto.

## Cadastro de clientes

Com a aplicação em execução, abra `/swagger-ui/index.html` no navegador para experimentar o endpoint ou consulte `/v3/api-docs`. Springdoc 3.2.1 foi selecionado pela compatibilidade declarada com Boot 4.2 e confirmado nos testes; Security Crypto 7.2.0 e validação usam versões gerenciadas pelo Boot.

Exemplo no PowerShell, usando credenciais fictícias:

```powershell
$body = @{ name = 'Matheus'; email = 'matheus@example.com'; password = 'SenhaDeExemplo123!' } | ConvertTo-Json
Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/users' -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body))
```

Resposta `201`: `id`, `name`, `email`, `role=CUSTOMER` e `createdAt`. `Location` identifica a conta criada, mas não existe GET público nessa URI. E-mail repetido retorna `409`; dados inválidos, JSON malformado e campos extras como `role` retornam `400` em `application/problem+json`. Erros de campo trazem `errors`, sem repetir os valores enviados.

Nome/e-mail perdem espaços externos; e-mail é salvo em minúsculas e tem índice único case-insensitive. Senha não é normalizada: mínimo de 8 caracteres e máximo de 72 bytes UTF-8, que pode representar menos de 72 caracteres. O banco guarda somente o hash BCrypt de custo 12 com prefixo `{bcrypt}`. Senha/hash não integram a resposta, e o DTO de entrada não inclui dados no `toString`. Logs web ficam em INFO para evitar diagnóstico detalhado de entradas.

O primeiro administrador será provisionado por operação explícita/restrita na etapa 4. O cadastro público não aceita perfil. Permanecem ausentes confirmação de e-mail, recuperação de senha e controles contra abuso; o 409 revela que um e-mail está cadastrado. O custo do hash exige medição antes de carga comercial. Resumo das alternativas e demais limites no ADR 0004.

## Banco, volume e migrações

O serviço `postgres` usa `postgres:18.7-bookworm`. A porta 5433 do host encaminha para 5432 no container e só é publicada em loopback. O volume `orderflow_postgres_data`, montado em `/var/lib/postgresql`, preserva os arquivos do PostgreSQL quando o container é recriado. O healthcheck indica que o servidor aceita conexões; a aplicação ainda precisa validar credenciais e schema.

Comandos no PowerShell, em `alphaZ`:

```powershell
wsl -d Ubuntu -- docker compose ps
wsl -d Ubuntu -- docker compose logs --tail=50 postgres
wsl -d Ubuntu -- docker compose exec postgres psql -U orderflow -d orderflow
wsl -d Ubuntu -- docker compose stop postgres
wsl -d Ubuntu -- docker compose up -d --wait
```

Os valores de `-U` e `-d` acima correspondem ao `.env.example`; ajuste-os se mudar usuário/banco. Na sessão `psql`, `\dt public.*` e `\dt orderflow_test.*` mostram as tabelas e `\q` encerra. Banco parado pode ser iniciado novamente com `up`. `stop` ou `Ctrl+C` no Compose em primeiro plano para o container, preservando seu volume. `down` remove containers e rede do projeto, preservando o volume nomeado. Adicionar `-v` a `down` remove também o volume e todos os dados: não faz parte do encerramento normal.

Variáveis de usuário, senha e banco inicializam um volume vazio. Alterar o `.env` depois não altera a senha do usuário já criado no PostgreSQL. Trate a mudança no banco e atualize a aplicação; não apague o volume como solução automática.

Flyway é o único mecanismo que altera o schema. Hibernate usa `ddl-auto=validate`; Open Session in View e scripts automáticos `schema.sql`/`data.sql` ficam desativados. `V1__create_users.sql` cria a primeira tabela e seu índice único; `flyway_schema_history` registra a aplicação. Depois de aplicada, uma migração deve ser preservada; alterações recebem novos arquivos.

O volume local não substitui backup. O usuário inicial do container é administrativo e foi reutilizado na aplicação por simplicidade local; ambientes comerciais devem separar privilégios de aplicação e migração. `.env` não substitui gestão de segredos e a conexão local não representa configuração TLS de produção.

## Validação da etapa 1 — 2026-12-15

- Wrapper: Maven 3.10.2 executando com Oracle JDK 25.0.2.
- `clean verify`: build aprovado, um teste executado, sem falhas, erros ou testes ignorados; JAR executável gerado.
- JAR iniciado em endereço local e porta aleatória: Tomcat iniciou e uma requisição HTTP real a `/` retornou `404`, conteúdo `application/problem+json` e status 404 no corpo. O processo foi encerrado após a verificação.
- Inicialização explícita do agente removeu a tentativa de carregamento dinâmico que havia apresentado erro. A JVM ainda pode emitir aviso informativo sobre compartilhamento de classes devido à instrumentação dos testes.

Logs locais: `.maven-cache/stage1-build.log` e `target/stage1-startup.log`; não são arquivos para versionamento. `clean` remove o conteúdo de `target`.

## Validação da etapa 2 — 2026-12-15

- Compose validado; imagem oficial baixada e container saudável em `127.0.0.1:5433`.
- `clean verify` aprovado: um teste, sem falhas, erros ou testes ignorados. O teste abriu uma conexão PostgreSQL real no schema `orderflow_test`.
- JAR iniciou com PostgreSQL 18.7, Flyway e Hibernate; uma chamada HTTP real recebeu 404 em Problem Details. Os históricos Flyway de `public` e `orderflow_test` foram criados, ainda sem migrações de negócio.
- Container efetivamente recriado, com alteração de seu identificador: um marcador de validação continuou acessível no volume. O schema temporário usado nessa comprovação foi removido depois.
- Banco inacessível: inicialização recusada, saída 1, sem iniciar uma API aparentemente pronta.
- Migração SQL propositalmente inválida em diretório local e schema exclusivos: inicialização recusada, saída 1, SQLState 42601. O schema temporário foi removido; o SQL inválido não faz parte dos recursos da aplicação.
- Após validar, o banco foi parado de forma normal, com saída 0 e volume preservado. Use o comando `up` acima para retomá-lo. Os demais projetos Docker não foram modificados.

Logs locais em `.maven-cache/stage2-build.log`, `.maven-cache/stage2-unavailable-db.log`, `.maven-cache/stage2-invalid-migration.log` e `target/stage2-startup.log`. A validação de alterações de tabelas de negócio começará com a primeira entidade na etapa 3.

## Validação da etapa 3 — 2026-12-15

- Build e 18 testes aprovados: cadastro, normalização, hash, limite UTF-8, dados ausentes/inválidos, JSON malformado, tentativa de enviar ADMIN, duplicidade, concorrência e documentação.
- Requisições simultâneas receberam 201/409 e geraram um usuário; o índice foi exercitado também com inserção direta de e-mail em outra capitalização.
- Testes verificaram ausência das senhas fictícias nas respostas e nos logs capturados. O hash persistido foi conferido com `PasswordEncoder.matches`.
- JAR por HTTP real: cadastro 201, duplicidade 409, tentativa de perfil ADMIN 400, OpenAPI e Swagger 200. V1 aplicada em `public`, além dos schemas de teste; Hibernate validou o mapeamento.
- O usuário temporário da verificação HTTP foi removido pelo seu ID/e-mail exatos; nenhum schema dos testes de cadastro permaneceu após a execução normal. Banco parado ao final, volume preservado.

Logs locais: `.maven-cache/stage3-build.log`, `.maven-cache/stage3-final-build.log` e `target/stage3-startup.log`. O estado futuro de JWT/permissões continua pendente da etapa 4.
