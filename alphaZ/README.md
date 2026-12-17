# OrderFlow

API de pedidos e pagamentos simulados para aprendizado e portfólio. A V1 será um monólito modular em Spring Boot com PostgreSQL. O roteiro completo está em [ETAPAS-V1.txt](../ETAPAS-V1.txt).

## Base atual — etapa 6

Java 25, Spring Boot 4.2.0 e Maven 3.10.2 pelo Wrapper. O ambiente verificado usa Oracle JDK 25.0.2. As bibliotecas de produção e teste usam as versões gerenciadas pelo Spring Boot.

Dependências atuais: Web MVC, DevTools, Web MVC Test, JPA/Hibernate, PostgreSQL, Flyway, Bean Validation, Spring Security, Security OAuth2 Resource Server e springdoc-openapi. Cadastro, login JWT, própria conta, catálogo e estoque estão implementados; não há credencial administrativa padrão. A etapa 6 reutiliza a stack existente, sem novas dependências.

Persistência verificada com PostgreSQL 18.7, Hibernate 7.4.15.Final, Flyway 12.11.0 e driver JDBC 42.7.14, sem sobrescrever versões gerenciadas pelo Boot. O Docker Engine 29.1.3 e o Compose 5.0.0 já estão disponíveis no Ubuntu/WSL desta máquina.

## Executar no PowerShell

Abra o terminal em `alphaZ`, com JDK 25 disponível no `PATH` ou em `JAVA_HOME`.

O `.env` local desta máquina já foi criado com senha aleatória. Em outro clone, prepare o arquivo e substitua a senha de exemplo antes de iniciar o banco:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

O Compose e o Spring leem esse arquivo. Use valores simples, sem aspas, comandos de shell, barras invertidas ou referências a outras variáveis; a senha gerada usa caracteres hexadecimais. Variáveis de ambiente do processo têm precedência sobre os valores locais. O arquivo `.env` é ignorado pelo Git; `.env.example` pode ser versionado.

O par RSA local desta máquina já está em `.secrets`, também ignorada pelo Git. Em um clone novo, gere o par uma vez, sem sobrescrever chaves existentes:

```powershell
if ((Test-Path .secrets/jwt-private.pem) -or (Test-Path .secrets/jwt-public.pem)) { throw 'Já existe parte ou todo o par de chaves; confira antes de gerar outro.' }
New-Item -ItemType Directory -Path .secrets -Force | Out-Null
wsl -d Ubuntu -- openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out .secrets/jwt-private.pem
if ($LASTEXITCODE -ne 0) { throw 'Falha gerando chave privada.' }
wsl -d Ubuntu -- openssl pkey -in .secrets/jwt-private.pem -pubout -out .secrets/jwt-public.pem
if ($LASTEXITCODE -ne 0) { throw 'Falha exportando chave pública.' }
```

Proteja o acesso à chave privada e não a copie para o repositório ou imagens. A aplicação exige um par compatível com ao menos 2048 bits. Caminhos podem ser configurados com `JWT_PRIVATE_KEY` e `JWT_PUBLIC_KEY`, usando recursos como `file:/caminho/chave.pem`. Execute a aplicação a partir de `alphaZ`; na IDE, configure esse diretório ou informe caminhos absolutos.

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

O servidor usa a porta 8080 por padrão. Cadastro está em `POST /api/v1/users`, login em `POST /api/v1/auth/login`, própria conta em `GET /api/v1/users/me` e catálogo em `GET /api/v1/products`. Administração de produtos usa `/api/v1/admin/products`. Rotas sem política explícita são negadas, inclusive `/`. Se a porta estiver ocupada, execute o JAR com `--server.port=8081` e ajuste as URLs dos exemplos.

O build exige PostgreSQL ativo e as credenciais locais. `connectsToPostgres` verifica conexão, produto e schema `orderflow_test`. Testes mutáveis de cadastro/autenticação usam schemas aleatórios, verificam seu nome antes de limpar usuários e os removem ao final. As chaves de teste são geradas temporariamente, sem depender de `.secrets`. Exercitam filtros, HTTP com MockMvc, regras e persistência real, incluindo concorrência. Ainda compartilham servidor/usuário com desenvolvimento; uma interrupção pode deixar schema temporário. Testcontainers continua previsto. A validação por socket HTTP do JAR também foi realizada separadamente.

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

Persistência está no [ADR 0003](docs/adr/0003-postgresql-docker-e-migracoes.md); cadastro no [ADR 0004](docs/adr/0004-cadastro-e-protecao-de-senhas.md); JWT no [ADR 0005](docs/adr/0005-autenticacao-jwt-e-primeiro-administrador.md); catálogo/preços no [ADR 0006](docs/adr/0006-catalogo-precos-e-desativacao.md). Estoque, compra e simulação financeira serão implementados nas etapas planejadas. Esta base não representa um sistema comercial pronto.

## Cadastro de clientes

Com a aplicação em execução, abra `/swagger-ui/index.html` no navegador para experimentar o endpoint ou consulte `/v3/api-docs`. Springdoc 3.2.1 foi selecionado pela compatibilidade declarada com Boot 4.2 e confirmado nos testes; Security Crypto 7.2.0 e validação usam versões gerenciadas pelo Boot.

Exemplo no PowerShell, usando credenciais fictícias:

```powershell
$body = @{ name = 'Matheus'; email = 'matheus@example.com'; password = 'SenhaDeExemplo123!' } | ConvertTo-Json
Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/users' -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body))
```

Resposta `201`: `id`, `name`, `email`, `role=CUSTOMER` e `createdAt`. `Location` identifica a conta criada, mas não existe GET público nessa URI. E-mail repetido retorna `409`; dados inválidos, JSON malformado e campos extras como `role` retornam `400` em `application/problem+json`. Erros de campo trazem `errors`, sem repetir os valores enviados.

Nome/e-mail perdem espaços externos; e-mail é salvo em minúsculas e tem índice único case-insensitive. Senha não é normalizada: mínimo de 8 caracteres e máximo de 72 bytes UTF-8, que pode representar menos de 72 caracteres. O banco guarda somente o hash BCrypt de custo 12 com prefixo `{bcrypt}`. Senha/hash não integram a resposta, e o DTO de entrada não inclui dados no `toString`. Logs web ficam em INFO para evitar diagnóstico detalhado de entradas.

O primeiro administrador usa a operação explícita abaixo. O cadastro público não aceita perfil. Permanecem ausentes confirmação de e-mail, recuperação de senha e controles contra abuso; o 409 revela que um e-mail está cadastrado. O custo do hash exige medição antes de carga comercial. Resumo das alternativas e demais limites no ADR 0004.

## Login, token e própria conta

```powershell
$loginBody = @{ email = 'matheus@example.com'; password = 'SenhaDeExemplo123!' } | ConvertTo-Json
$loginResult = Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/auth/login' -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($loginBody))
Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/users/me' -Headers @{ Authorization = "Bearer $($loginResult.accessToken)" }
```

Login retorna `accessToken`, `tokenType=Bearer` e `expiresIn=900` segundos. No Swagger, faça login e cole somente `accessToken` em **Authorize**; a interface monta o cabeçalho Bearer nas operações protegidas. A resposta de login não deve ser armazenada em cache.

JWT contém identificador da conta, emissor, destinatário e datas; sua assinatura não cifra o conteúdo. Validação aceita somente RS256, emissor/destinatário configurados e datas válidas, com 30 segundos de tolerância de relógio. `JWT_ACCESS_TOKEN_TTL` aceita duração ISO-8601 entre 1 minuto e 1 hora, padrão `PT15M`. O endereço de `JWT_ISSUER` é um identificador, sem consulta externa.

Cada requisição Bearer válida consulta a conta/perfil atuais no banco. Desabilitar/excluir a conta rejeita tokens existentes; retirar ADMIN faz a próxima tentativa administrativa retornar 403. A coluna `enabled` permite representar bloqueio, mas ainda não há endpoint de gerenciamento de contas. Catálogo administrativo já utiliza `/api/v1/admin/**`; `/api/v1/admin/security-check` continua sendo uma rota exclusiva dos testes de segurança.

Sem sessão, autenticação por cookie, Basic ou formulário. CSRF está desativado para esse transporte por cabeçalho; CORS não foi aberto para frontend externo. Cadastro/login e documentação GET são públicos; `/users/me` exige autenticação; o restante é negado até receber política explícita. 401 indica autenticação ausente/inválida; 403 indica falta de permissão. Swagger/OpenAPI ficam acessíveis no ambiente local; reavaliar exposição em produção.

Não há refresh token, blacklist ou revogação individual por logout. Remover o token no cliente não invalida uma cópia. Alterar senha não revoga tokens anteriores; reativar uma conta readmite os ainda válidos. Trocar o único par RSA invalida tokens antigos, sem rotação automática. O custo da permissão imediata é depender do banco por requisição. HTTPS, proteção contra abuso e gestão comercial de segredos permanecem necessários para implantação real.

## Provisionar o primeiro administrador

Com banco ativo, chaves disponíveis e JAR gerado, execute uma vez no PowerShell em `alphaZ`. As credenciais entram por ambiente temporário; a senha não é passada nos argumentos do processo:

```powershell
$env:ORDERFLOW_BOOTSTRAP_NAME = Read-Host 'Nome do administrador'
$env:ORDERFLOW_BOOTSTRAP_EMAIL = Read-Host 'E-mail do administrador'
$adminPasswordInput = Read-Host 'Senha do administrador' -AsSecureString
$adminPasswordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($adminPasswordInput)
try {
    $env:ORDERFLOW_BOOTSTRAP_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($adminPasswordPointer)
    java -jar .\target\orderflow-0.0.1-SNAPSHOT.jar --spring.profiles.active=bootstrap-admin --spring.main.web-application-type=none
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($adminPasswordPointer)
    $adminPasswordInput.Dispose()
    Remove-Item Env:ORDERFLOW_BOOTSTRAP_NAME,Env:ORDERFLOW_BOOTSTRAP_EMAIL,Env:ORDERFLOW_BOOTSTRAP_PASSWORD -ErrorAction SilentlyContinue
}
```

O perfil não aceita execução web. Um lock transacional PostgreSQL serializa a primeira criação, inclusive com duas invocações concorrentes. Repetir conta ADMIN ativa e mesma senha não altera nada. Senha diferente, tentativa de promover CUSTOMER e tentativa de criar outro primeiro administrador são recusadas. Não é um comando de recuperação de senha. Depois, execute a API normalmente e use o mesmo login de clientes. Nenhuma credencial administrativa padrão foi criada no desenvolvimento; os testes usaram schemas temporários.

## Catálogo e administração de produtos

Todas as consultas exigem Bearer. Cliente e administrador podem consultar produtos ativos:

```text
GET /api/v1/products?page=0&size=20
GET /api/v1/products/{id}
```

Somente ADMIN pode usar:

```text
POST   /api/v1/admin/products        -> 201 + Location
GET    /api/v1/admin/products        -> 200, inclui desativados
GET    /api/v1/admin/products/{id}   -> 200, inclui desativados
PUT    /api/v1/admin/products/{id}   -> 200
DELETE /api/v1/admin/products/{id}   -> 204, desativação lógica
```

Exemplo de corpo para criar/substituir os detalhes, usando o token de uma conta ADMIN em `$loginResult`:

```powershell
$productBody = @{ name = 'Mouse'; description = 'Mouse sem fio'; price = [decimal]99.90 } | ConvertTo-Json
$createdProduct = Invoke-RestMethod -Uri 'http://localhost:8080/api/v1/admin/products' -Method Post -ContentType 'application/json; charset=utf-8' -Headers @{ Authorization = "Bearer $($loginResult.accessToken)" } -Body ([Text.Encoding]::UTF8.GetBytes($productBody))
```

Nome é obrigatório, com até 160 caracteres; descrição é opcional, até 2000, e branco vira `null`. `PUT` substitui nome, descrição e preço, sem mudar ID/atividade. Corpo com estado, moeda ou campos desconhecidos é rejeitado. O produto nasce ativo e a resposta informa `currency=BRL`, preço, atividade e datas.

Preço usa `BigDecimal`/`NUMERIC(12,2)`, entre R$ 0,01 e R$ 9.999.999.999,99. Entrada com casas extras recebe 400, sem arredondamento silencioso. `setScale(2, UNNECESSARY)` completa casas faltantes sem perda de precisão. Não há conversão monetária ou produtos gratuitos nesta V1.

Páginas começam em zero, padrão 20 itens, máximo 100. A resposta contém `items`, `page`, `size`, `totalElements` e `totalPages`, ordenada por nome/ID. Paginação inválida é 400. O DTO evita depender do JSON interno do Spring Data; filtros e ordenação configurável serão evoluídos depois.

`DELETE` mantém o registro e o retira do catálogo comum. Repetição sequencial permanece 204. O cliente recebe 404 para produto desativado/inexistente, enquanto ADMIN ainda pode consultar e editar detalhes, sem reativá-lo. Não há exclusão física ou reativação por API nesta etapa.

Hibernate usa `@Version` para rejeitar gravação de uma versão antiga em transações concorrentes; o handler retorna 409 e orienta consultar o estado atual. Desde a etapa 6, edição/desativação também adquirem o mesmo bloqueio pessimista das movimentações de estoque. Não existe retry automático. O contrato de edição dos detalhes ainda não exige versão/ETag do cliente: uma tela antiga enviada depois de outra transação já concluída pode sobrescrever detalhes sequencialmente. Paginação também não garante fotografia imutável entre requisições.

Desativação preserva o ID, mas preços históricos serão copiados para itens de pedido na etapa 7. A compra revalidará produto/estoque em sua transação. `active` não representa quantidade disponível.

## Estoque — etapa 6

Cada produto começa com zero unidades disponíveis, inclusive os anteriores à V4. Quantidades são inteiras, entre zero e 2.147.483.647. As rotas abaixo exigem ADMIN e permitem consultar/movimentar também produtos inativos:

- `GET /api/v1/admin/products/{productId}/stock`: retorna `productId`, `availableQuantity` e `version`.
- `POST /api/v1/admin/products/{productId}/stock/additions`, corpo `{"quantity":5}`: soma cinco ao saldo atual sob bloqueio; retorna 200 com novo saldo/versão. Quantidade deve ser positiva. Repetir adiciona novamente: não é uma operação idempotente.
- `PUT /api/v1/admin/products/{productId}/stock`, corpo `{"quantity":12,"expectedVersion":3}`: substitui o saldo por doze se a versão ainda for três; retorna 200 com saldo/versão persistidos. A quantidade pode ser zero. Versão antiga resulta em 409, sem sobrescrever movimentações recentes.

`version` é do produto inteiro: mudar preço/nome também invalida uma versão consultada. Após um conflito, reconcilie a contagem com as movimentações ocorridas; não copie automaticamente a versão nova para reenviar uma contagem antiga. Consulta de saldo não reserva unidades. Entrada inválida é 400; sem login 401; cliente 403; produto inexistente 404; overflow, versão divergente ou disputa de lock 409. JSON fracionário não é convertido silenciosamente para quantidade inteira.

`inventory.api.InventoryService.reserve` e `release` são contratos internos, sem rotas HTTP, para a futura orquestração. Exigem transação já aberta (`MANDATORY`), de 1 a 100 produtos distintos, quantidades positivas e usam DTOs sem entidades JPA. `reserve` bloqueia todos os produtos em ordem fixa de ID, verifica atividade/saldo, reduz disponível e devolve nome/preço/quantidade sob o mesmo bloqueio. `release` soma unidades mesmo se o produto foi desativado. Falha desfaz o lote; a transação da compra poderá desfazer também as outras operações.

Edição/desativação, adição, ajuste, reserva e devolução compartilham `ProductLockService.lockAll` e `ProductRepository.findForUpdate` (`PESSIMISTIC_WRITE`). Os locks do PostgreSQL duram até commit/rollback e coordenam conexões de múltiplas instâncias. A espera foi limitada a cinco segundos por aquisição; não é um timeout total da transação/lote. Conflito de versão e falha de bloqueio retornam 409 sem repetição automática. O CHECK do banco impede saldo negativo. Ordem comum reduz deadlocks; a orquestração deve pedir o conjunto completo de produtos numa chamada, sem adquirir novos lotes em ordem diferente na mesma transação.

O disponível fica na linha do produto para coordenar preço, atividade e saldo com um único protocolo. A desvantagem é contenção: editar uma descrição também espera uma movimentação. `@Version` continua protegendo contra entidade antiga no contexto JPA; erro resulta em rollback, não refresh/retry automático. O flush antes dos locks preserva alterações anteriores na mesma transação, mas também pode antecipar execução de SQL pendente sem confirmar a transação.

Não há registro de cada movimentação, identificação do pedido dono da reserva, expiração, depósitos ou estoque fracionário. Reserva é redução do disponível para uma transação local imediata; não é carrinho com prazo. Devolução não identifica sozinha sua origem nem impede duplicidade: pedidos/cancelamentos deverão autorizar e controlar sua repetição. Incrementos também podem duplicar após perda de resposta e reenvio. Locks/constraints não corrigem contagens físicas erradas ou SQL direto que ignore o protocolo. A etapa 12 aprofundará alternativas/testes; pagamentos remotos e reservas distribuídas exigirão redesenho na V2. Decisão completa: [ADR 0007](docs/adr/0007-estoque-transacoes-e-bloqueios.md).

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

Flyway é o único mecanismo que altera o schema. Hibernate usa `ddl-auto=validate`; Open Session in View e scripts automáticos `schema.sql`/`data.sql` ficam desativados. V1 cria usuários/índice; V2 adiciona `enabled`; V3 cria produtos, preço e versão; V4 adiciona saldo disponível e CHECK não negativo. `flyway_schema_history` registra a aplicação. Migrações aplicadas devem ser preservadas; alterações recebem novos arquivos.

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

## Validação da etapa 4 — 2026-12-16

- Build e 43 testes aprovados, sem falhas, incluindo todos os testes anteriores.
- Login, claims, ausência de sessão/cookie, mensagens genéricas, tokens ausentes/malformados/expirados/adulterados, assinatura estrangeira, algoritmo HMAC indevido e emissor/destinatário incorretos.
- Permissão retirada e conta bloqueada/excluída surtiram efeito com o mesmo token; claim de perfil não elevou privilégio. Rotas sem política foram negadas e Swagger documentou Bearer.
- Bootstrap idempotente, sem promoção de cliente ou troca de senha; concorrência criou somente um primeiro administrador.
- CLI real: primeira criação e repetição terminaram com saída 0; senha diferente foi recusada. HTTP real: cadastro 201, login/conta 200, ausência de token/senha incorreta 401 e cliente em rota administrativa 403.
- Mesmo token continuou válido após reiniciar a aplicação com o mesmo par RSA. Senhas/tokens fictícios não apareceram nos logs verificados. V2 aplicada no desenvolvimento e nos testes.
- Schema do probe e schemas de testes foram removidos; banco parado, volume preservado. Não foi criada conta administrativa padrão em `public`.

Evidências locais em `.maven-cache/stage4-build.log`, `.maven-cache/stage4-final-build.log`, `.maven-cache/stage4-bootstrap-*.log` e `.maven-cache/stage4-http-*.log`. Chaves de teste são efêmeras; `.secrets` contém somente o par local de desenvolvimento.

## Validação da etapa 5 — 2026-12-16

- Build e 77 testes aprovados, incluindo os 43 anteriores e 34 casos do catálogo.
- Validação de criação/edição, extremos monetários, restrições do PostgreSQL, consultas paginadas, perfis/ausência de login, inexistência e documentação.
- Desativação sequencial idempotente preservou o registro e não foi desfeita por edição de detalhes. Uma transação com edição antiga foi rejeitada após desativação confirmada, sem sobrescrever nome/preço/atividade.
- JAR por HTTP real: criação 201, consulta/edição administrativa 200, tentativa de cliente 403, preço/paginação inválidos 400, desativação repetida 204 e consulta comum de inativo 404. A administração continuou recuperando o registro inativo.
- V3 aplicada em `public` e nos schemas de teste. Dados temporários de validação removidos; banco parado com volume preservado, sem criar conta administrativa padrão no desenvolvimento.

Evidências locais em `.maven-cache/stage5-build.log` e `.maven-cache/stage5-http-startup.log`. Os testes de catálogo usam JWTs assinados, filtros reais e schema aleatório próprio.

## Validação da etapa 6 — 2026-12-17

- `clean verify` aprovado: 111 testes, sem falhas, erros ou ignorados; 77 anteriores e 34 casos de estoque. Nenhuma nova dependência.
- PostgreSQL real: disputa pela última unidade, incrementos que se acumulam, ajuste antigo após reserva, atividade/preço revalidados após espera, edição de catálogo preservando saldo e lotes em ordem inversa. `pg_blocking_pids` confirmou espera real da segunda transação.
- Reserva/devolução exigem transação externa; erro posterior ou item inválido desfaz todo o lote. Reserva seguida de devolução na mesma transação preservou o saldo. Entidade antiga no contexto JPA foi recusada sem movimentar saldo desatualizado.
- Limites, CHECK do banco, quantidades fracionárias, permissões, erros e documentação validados. Espera real acima de cinco segundos recebeu 409 e não alterou o saldo.
- JAR via HTTP: saldo inicial zero; adições simultâneas de dois/três retornaram 200, saldo cinco e versão dois; ajuste antigo 409, ajuste atual 200, quantidade fracionária 400 e escrita por cliente 403. OpenAPI 200 com contrato de conflito.
- V4 aplicada em `public` e nos testes. Schemas temporários removidos, nenhum produto/administrador de validação deixado no desenvolvimento; banco parado normalmente e volume preservado.

Evidências locais: `.maven-cache/stage6-build.log`, `.maven-cache/stage6-stock.log`, `.maven-cache/stage6-http-startup.log` e `.maven-cache/stage6-public-startup.log`. Os testes podem ser executados com o comando de `clean verify` já documentado, com PostgreSQL iniciado. A verificação final reutilizou dependências locais com `--offline`, evitando consultas de metadados remotos; use essa opção apenas quando as dependências já estiverem no cache. A primeira execução identificou conflito de versão ao bloquear entidade antiga; ajustamos a expectativa ao comportamento seguro do Hibernate, documentado no ADR 0007.
