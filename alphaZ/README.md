# OrderFlow

API de pedidos e pagamentos simulados para aprendizado e portfólio. A V1 será um monólito modular em Spring Boot com PostgreSQL. O roteiro completo está em [ETAPAS-V1.txt](../ETAPAS-V1.txt).

## Base atual — etapa 12

Java 25, Spring Boot 4.2.0 e Maven 3.10.2 pelo Wrapper. O ambiente verificado usa Oracle JDK 25.0.2. As bibliotecas de produção e teste usam as versões gerenciadas pelo Spring Boot.

Dependências atuais: Web MVC, DevTools, Web MVC Test, JPA/Hibernate, PostgreSQL, Flyway, Bean Validation, Spring Security, Security OAuth2 Resource Server e springdoc-openapi. Cadastro, login JWT, própria conta, catálogo, estoque, pedidos, pagamentos simulados, compra idempotente, cancelamento e consultas filtradas/histórico financeiro estão implementados; não há credencial administrativa padrão. A etapa 12 aprofunda a validação de concorrência e a comparação de alternativas; mantém o protocolo de produção, a stack e o schema existentes, sem dependências ou migrações novas.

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

Não há registro de cada movimentação, identificação do pedido dono da reserva, expiração, depósitos ou estoque fracionário. Reserva é redução do disponível para uma transação local imediata; não é carrinho com prazo. Devolução não identifica sozinha sua origem nem impede duplicidade: pedidos/cancelamentos autorizam e controlam sua repetição. Incrementos também podem duplicar após perda de resposta e reenvio. Locks/constraints não corrigem contagens físicas erradas ou SQL direto que ignore o protocolo. A etapa 12 aprofundou alternativas/testes; pagamentos remotos e reservas distribuídas exigirão redesenho na V2. Decisão completa: [ADR 0007](docs/adr/0007-estoque-transacoes-e-bloqueios.md).

## Pedidos — etapa 7

Rotas de leitura com JWT:

- `GET /api/v1/orders?page=0&size=20`: resumos dos pedidos da própria conta, identificada pelo JWT. Parâmetros como `customerId` não selecionam outro titular.
- `GET /api/v1/orders/{id}`: detalhe com itens históricos; pedido alheio/inexistente retorna o mesmo 404.
- `GET /api/v1/admin/orders?page=0&size=20`: resumos de todas as contas, somente ADMIN.
- `GET /api/v1/admin/orders/{id}`: detalhe administrativo, somente ADMIN.

Padrão de paginação: base zero, 20 itens e máximo 100, por criação decrescente e ID decrescente como desempate. Resumo inclui `id`, `customerId`, `status`, `total`, `currency`, `createdAt`, `updatedAt`; detalhe acrescenta `confirmedAt`, `canceledAt` e `items`. Cada item tem posição base zero, produto, nome histórico, preço unitário histórico, quantidade e subtotal. Os valores permanecem BRL. `POST /api/v1/orders` realiza a compra e `POST /api/v1/orders/{id}/cancel` solicita cancelamento, conforme seções abaixo. Edição, confirmação manual e exclusão continuam sem endpoint. Em uma base vazia, a lista retorna 200 vazia; fixtures dos testes não ficam no desenvolvimento.

V5 cria `orders` e `order_items`. `PurchaseOrder` reúne os itens e calcula o total; não recebe total pronto. O preço unitário mantém os limites do catálogo, e o total usa `NUMERIC(24,2)` para suportar somas de até 100 produtos com quantidade máxima do estoque. Usuário/produto são UUIDs com FKs; a única relação JPA é pedido–itens, dentro do módulo. As FKs impedem remover fisicamente usuário/produto referenciados e não apagam histórico em cascata.

Snapshots são cópias do nome/preço no momento da criação interna; alterações e desativação posteriores no catálogo não mudam o pedido. Não há setters para dados dos itens; coleção retornada é não modificável e colunas históricas são `updatable=false`. Isso protege os caminhos JPA oferecidos, não SQL privilegiado. Total e subtotal são calculados com BigDecimal; a aplicação garante a soma, enquanto CHECKs/FKs protegem linhas e referências. Não há trigger para conferir soma/obrigar itens contra SQL direto.

`OrderLifecycleService.createPending/confirm/cancel` exige transação externa. Estados permitidos: PENDING → CONFIRMED, PENDING → CANCELED e CONFIRMED → CANCELED; cancelado é terminal. Repetir uma transição inválida gera conflito; a orquestração futura definirá resposta idempotente. Datas registram as transições e a confirmação é preservada após cancelar. `@Version` impede que transição antiga sobrescreva uma atualização concorrente; não faz sozinho coordenação financeira ou devolução de estoque.

Esses métodos são internos e confiam no chamador. `createPending` não verifica sozinho preço atual, reserva ou pagamento: `PurchaseService` obtém os fatos pelo contrato público de inventory sob bloqueio e monta as linhas. `CancellationService` coordena estorno/estoque antes de cancelar; mudar apenas o estado não realiza o cancelamento comercial. Não há endpoints avulsos para os métodos internos do ciclo de vida. Não há frete, tributos, descontos, entrega, itens editáveis, múltiplas moedas ou estados para provedor externo assíncrono.

`OrderService.findMine` filtra dono e pedido na consulta; listagem comum também filtra dono no banco. ADMIN só vê terceiros pelo prefixo administrativo. Detalhe usa EntityGraph para carregar itens e monta DTO dentro da transação, com Open Session in View desativado; páginas não carregam coleções. FKs acoplam o schema no banco único; extração dos módulos na V2 exigirá outra estratégia de integridade. Decisão completa: [ADR 0008](docs/adr/0008-pedidos-historico-e-titularidade.md).

## Pagamentos e estornos simulados — etapa 8

Não há endpoints HTTP financeiros avulsos de escrita. Os contratos internos de `payment.api` são usados pela compra e pelo cancelamento; não existe rota para cobrar ou estornar contornando pedido/autorização. A etapa 11 permite consultar pagamento/estornos de um pedido autorizado, conforme seção abaixo. OpenAPI descreve as rotas existentes.

- `PaymentService.charge(PaymentRequest)`: recebe ID do pedido e valor, exige transação existente, registra uma reivindicação PENDING antes de chamar `PaymentProcessor.charge(ChargeCommand)` e completa APPROVED ou DECLINED. Retorna `PaymentReceipt` com ID, pedido, valor/moeda, status/código e datas.
- `PaymentService.refund(paymentId)`: exige a mesma disciplina transacional, bloqueia o pagamento, verifica aprovação e chama `PaymentProcessor.refund(RefundCommand)` com valor integral e referência da cobrança original. Retorna `RefundReceipt`; uma recusa fica registrada e admite nova tentativa. Após um estorno aprovado, a repetição retorna seu recibo sem nova chamada ao processador.
- `PaymentProcessor`: interface de cobrança/estorno, com commands e `ProcessingResult` sem entidades JPA. O resultado é final, possui referência/código limitados e não pode ser null/PENDING. O service depende da interface; o Spring injeta a implementação escolhida em `PaymentConfiguration`.

O simulador local não usa rede, dinheiro, cartão ou dados bancários. Por padrão aprova ambas as operações. Para exercitar recusas ao iniciar a instância, use `.env` ou variáveis do processo:

```properties
SIMULATOR_CHARGE_APPROVED=false
SIMULATOR_REFUND_APPROVED=true
```

Essas opções são independentes e globais à instância, não parâmetros de requisição. O resultado é determinístico por configuração/operação, com referência baseada no UUID. Desde a etapa 9, a configuração da cobrança pode ser exercitada pelo fluxo HTTP de compra; não existe endpoint de simulação avulsa. Reinicie a aplicação após mudar as opções. Não alterar o `.env` real por padrão; `.env.example` documenta os valores iniciais.

Existe no máximo um pagamento final por pedido: repetir mesmo pedido/valor retorna seu resultado, inclusive se recusado; valor divergente ou PENDING gera conflito. A consulta inicial não basta sob concorrência, por isso o INSERT único é enviado com flush antes da chamada. Quem perde a disputa financeira direta recebe conflito e deve consultar/repetir em outra transação; não recuperamos a conexão da transação invalidada por erro SQL. A idempotência de requisições de compra, com chave/conteúdo/escopo, foi implementada na etapa 9 e será consolidada na 13.

No estorno, bloqueio pessimista do pagamento coordena tentativas; índice único parcial permite várias recusas e um único estorno APPROVED por pagamento. A cobrança permanece APPROVED depois do estorno: seu resultado original não muda; a tabela refunds registra o efeito de estornar. Recusa de negócio é retorno persistido; falha inesperada/resultado inválido ou erro posterior provoca rollback local. `flush` não confirma a transação do chamador. A espera de lock é limitada a cinco segundos por aquisição, sem retry automático ou timeout global da operação.

V6 cria `payments` e `refunds`, com FKs por ID, valores positivos exatos em BRL, estados/datas e versão. Módulo financeiro não importa entidades/repositories de pedidos, não altera pedido/estoque e confia na futura orquestração para titularidade, elegibilidade e igualdade entre valor cobrado e total. O estorno copia o valor do pagamento e não aceita quantia arbitrária. SQL privilegiado ainda pode burlar regras entre tabelas; CHECKs/FKs/índices não equivalem a auditoria financeira inviolável. Não há taxas, parcelas, estorno parcial ou retry de pagamento recusado no mesmo pedido.

Uma implementação externa pode mapear os comandos da interface, mas o contrato atual só representa decisões finais imediatas. Resposta perdida após cobrança exige resultado desconhecido, idempotência do provedor, webhooks, autenticação e reconciliação. Não substituir o simulador por uma chamada remota lenta sob estes locks. Rollback não desfaz efeito externo; UUID gerado numa transação abortada pode mudar no retry. Essas limitações orientarão a V2. Detalhes: [ADR 0009](docs/adr/0009-processador-financeiro-e-simulador.md).

## Compra transacional — etapa 9

`POST /api/v1/orders` exige JWT, `Content-Type: application/json` e header obrigatório `Idempotency-Key` UUID. O corpo aceita somente produtos/quantidades, de 1 a 100 produtos distintos; não aceita preço, total, titular ou resultado do pagamento:

```json
{"items":[{"productId":"UUID_DO_PRODUTO","quantity":2}]}
```

Exemplo no PowerShell, com um produto real abastecido e o token do login em `$accessToken`:

```powershell
$purchaseKey = [Guid]::NewGuid().ToString()
$purchaseHeaders = @{ Authorization = "Bearer $accessToken"; 'Idempotency-Key' = $purchaseKey }
$purchaseBody = @{ items = @(@{ productId = 'UUID_DO_PRODUTO'; quantity = 2 }) } | ConvertTo-Json -Depth 4
Invoke-WebRequest -Method Post -Uri http://localhost:8080/api/v1/orders -Headers $purchaseHeaders -ContentType application/json -Body $purchaseBody
```

Para reenviar por perda de resposta, reutilize `$purchaseHeaders` e `$purchaseBody`; não gere outra chave. Uma nova intenção de compra recebe nova chave. Mesma chave usada por contas diferentes tem escopos independentes; chaves diferentes podem comprar os mesmos itens novamente.

A resposta 201 contém `order` (detalhe com snapshots) e `payment` (recibo). Aprovação resulta em CONFIRMED/APPROVED e redução definitiva do disponível. Recusa também retorna 201 porque registra pedido CANCELED/pagamento DECLINED, devolvendo as unidades na mesma transação. `Location` aponta para `/api/v1/orders/{id}`, `Cache-Control` é no-store e `Idempotency-Replayed` informa false na execução ou true na reapresentação. Erros de entrada/header são 400, sem autenticação 401, produto ausente 404, falta de estoque/inatividade/conflito de chave ou espera excedida 409; falha inesperada é 500 seguro e rollback local.

Uma transação READ_COMMITTED coordena reivindicação da chave, bloqueio/reserva, snapshots, pedido, pagamento simulado, confirmação ou devolução/cancelamento e recibo. Preços são os do banco sob o protocolo de inventory. Não há acesso a repositories ou entidades de outros módulos. Um erro posterior ao pagamento/flush também desfaz estoque, pedido, pagamento e chave locais; recusa comercial é registrada e confirmada, não tratada como exceção de sistema.

V7 cria `purchase_requests`: chave composta por usuário/UUID, conteúdo canônico, pedido e JSON original. Os produtos são ordenados por ID antes da comparação; inverter a lista ou mudar espaços/ordem de campos do JSON não cria nova compra. Comparação usa texto completo, sem hash, pois o conteúdo limitado cabe em 5.000 caracteres. Mesmo conteúdo retorna status/body/Location originais; conteúdo diferente com chave confirmada retorna 409, sem novos efeitos.

Após um SELECT inicial, `INSERT ... ON CONFLICT DO NOTHING` deixa o índice único decidir quem executa. Um concorrente aguarda a primeira transação; após seu commit, lê o recibo; após seu rollback, pode adquirir a chave e executar. Espera pela chave é limitada a cinco segundos por aquisição, com 409 orientando reenvio. O repository traduz especificamente lock indisponível/deadlock do PostgreSQL; não esconde outros erros SQL. READ_COMMITTED permite que a consulta seguinte veja o registro confirmado. Não existe retry automático, 202 ou endpoint de consulta de chave.

Não há expiração/limpeza automática na V1: chaves e recibos são retidos junto ao histórico. Removê-los manualmente permite nova execução, portanto TTL exigirá outra política explícita. Após rollback, a chave não fica gravada e pode ser reutilizada, inclusive depois de abastecer estoque. O recibo original é uma fotografia da compra, não o estado atual: eventual cancelamento futuro não mudará o replay; use GET do pedido para a situação atual. Mudanças de formato da API precisarão considerar recibos antigos.

Custos: JSON duplicado, retenção crescente e locks durante o simulador local. Os cinco segundos são limite por aquisição, não timeout total da transação/lote. Não há identificação automática de intenção humana entre chaves distintas ou cobrança externa exatamente uma vez. Um provedor real exige outra coordenação e resultados desconhecidos; rollback local não desfaz cobrança externa. Etapas 12/13 aprofundarão concorrência/idempotência, mantendo as proteções já entregues. Decisão: [ADR 0010](docs/adr/0010-compra-atomica-e-idempotencia.md).

## Cancelamento e estorno — etapa 10

`POST /api/v1/orders/{id}/cancel` exige JWT e permite apenas o titular do pedido. `POST /api/v1/admin/orders/{id}/cancel` exige ADMIN e permite cancelar pedidos de outras contas. ADMIN na rota comum vê apenas os próprios pedidos. Ambas as rotas são sem corpo de entrada e não exigem Idempotency-Key; valor e quantidades vêm dos registros originais, sem seleção de itens/valor parcial.

Exemplo com o token do titular em `$accessToken` e o ID obtido na compra em `$orderId`:

```powershell
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/orders/$orderId/cancel" -Headers @{ Authorization = "Bearer $accessToken" }
```

Resposta 200 contém `order` e `refund`. Se o estorno for aprovado, order.status é CANCELED e refund.status APPROVED; todas as unidades voltam ao disponível, inclusive de produtos desativados. Se recusado, a tentativa é registrada com DECLINED e o pedido permanece CONFIRMED, sem alterar saldo. Portanto 200 indica solicitação processada, não necessariamente cancelamento aprovado. Confira os estados. Já cancelado retorna estado atual e o estorno aprovado existente, ou refund null quando não houve estorno, como em compra recusada.

Depois de um sucesso, repetir não estorna nem devolve unidades de novo. Depois de recusa, outra solicitação é nova tentativa de negócio, podendo gerar outra recusa ou um sucesso. Não há retry automático nem resposta congelada para cancelamento; a garantia é do efeito bem-sucedido, não de body idêntico. Duas chamadas simultâneas aguardam o mesmo pedido: se a primeira cancela, a segunda apenas consulta; se a primeira é recusada, a segunda pode tentar novamente.

CancellationService bloqueia e revalida o pedido, chama `PaymentService.refundForOrder`, usa `InventoryService.release` e cancela dentro de uma transação READ_COMMITTED. O bloqueio segue pedido → pagamento → produtos em ordem fixa. A consulta do titular já filtra seu ID vindo do JWT. Itens históricos são carregados dentro da transação; não há fetch join de coleção no SELECT bloqueante. As tabelas/índices existentes já atendem: nenhuma migração ou dependência nova.

Sem autenticação é 401, cliente no prefixo administrativo 403, pedido alheio/inexistente 404, ID malformado 400, pedido pendente/pagamento inelegível ou disputa 409. Espera por lock continua limitada a cinco segundos por aquisição, não à duração total. Exceção inesperada é 500 seguro com rollback de todos os efeitos locais; até falha depois de simular estorno/devolver unidades desfaz os registros locais. Saldo no limite int pode impedir devolução e provocar rollback, exigindo conferência operacional do estoque.

O estorno usa o valor cobrado originalmente; mudar o preço do catálogo não muda o reembolso. O recibo idempotente da compra permanece original, enquanto GET do pedido mostra seu estado atual cancelado. Não há cancelamento parcial, logística de devolução, prazo comercial ou trilha inviolável do solicitante. As rotas financeiras avulsas permanecem bloqueadas. Provedor real exigiria outra coordenação: rollback local não desfaz estorno externo, e retry poderia duplicá-lo. Decisão: [ADR 0011](docs/adr/0011-cancelamento-estorno-e-devolucao.md).

## Consultas, filtros e histórico — etapa 11

As listagens continuam com `page=0`, `size=20`, máximo 100, e agora aceitam filtros combinados antes da paginação/contagem no banco. Não filtre uma página já recebida esperando que seus totais representem todo o banco. `sort` e `direction` são enums: valores fora da lista retornam 400; ID desempata na mesma direção.

- `GET /api/v1/products`: `name` (contém texto literal sem distinguir maiúsculas/minúsculas pelo banco), `minPrice`, `maxPrice` inclusivos em BRL; `sort=NAME|PRICE|CREATED_AT`, `direction=ASC|DESC`. Padrão NAME/ASC. Sempre somente ativos. %, _ e barra invertida são tratados literalmente, não como curingas. Não há remoção de acentos/relevância textual.
- `GET /api/v1/admin/products`: mesmos filtros, mais `active=true|false` opcional. Ausente inclui ambos; filtro de atividade não está disponível ao cliente comum.
- `GET /api/v1/orders`: `status=PENDING|CONFIRMED|CANCELED`, `createdFrom`, `createdTo`, `sort=CREATED_AT|TOTAL`, `direction=ASC|DESC`. Padrão CREATED_AT/DESC. Titular sempre vem do JWT.
- `GET /api/v1/admin/orders`: mesmos filtros, mais `customerId` UUID opcional. Ausente inclui todas as contas; na rota comum esse parâmetro não muda o titular.

Datas são instantes ISO com fuso, como `2026-01-01T00:00:00Z` ou `2025-12-31T21:00:00-03:00`. O período é `[createdFrom, createdTo)`: início incluído, fim excluído. Se ambos forem informados, início deve ser anterior ao fim. O filtro é sobre criação, não sobre processamento/última alteração. Faixa de preço invertida, períodos inválidos, filtros tipados malformados e paginação inválida retornam 400. Parâmetros desconhecidos podem ser ignorados pelo MVC; não entram no SQL nem permitem selecionar outro titular.

Exemplos (com JWT):

```text
GET /api/v1/products?name=mouse&minPrice=10.00&maxPrice=100.00&sort=PRICE&direction=ASC
GET /api/v1/orders?status=CANCELED&createdFrom=2026-01-01T00:00:00Z&createdTo=2026-02-01T00:00:00Z
```

O histórico financeiro é por pedido, não um extrato agregado de todos os pedidos:

- `GET /api/v1/orders/{id}/payment`: cobrança original em PaymentReceipt, incluindo resultado/código, valor e datas. Pedido próprio sem pagamento retorna 404.
- `GET /api/v1/orders/{id}/refunds`: página de tentativas em RefundReceipt; filtros `status=PENDING|APPROVED|DECLINED`, `createdFrom`, `createdTo`, `sort=CREATED_AT|STATUS` e `direction=ASC|DESC`. Padrão CREATED_AT/DESC. Pedido próprio sem pagamento/estorno retorna página vazia.
- `GET /api/v1/admin/orders/{id}/payment` e `/refunds`: mesmas consultas, somente ADMIN para qualquer pedido. ADMIN na rota comum continua limitado aos próprios pedidos.

Pedido alheio/inexistente é 404, sem revelar titular/dados financeiros. Sem login é 401; cliente no prefixo administrativo é 403. As respostas financeiras têm Cache-Control no-store. Não existe parâmetro para trocar paymentId: ele é localizado pelo pedido autorizado. A cobrança original continua APPROVED após estorno, e as tentativas de estorno mostram separadamente recusas e aprovação. Essas consultas não alteram estoque, pedido ou financeiro.

OrderFinancialService verifica titularidade/existência no repository de pedidos e chama PaymentQueryService por DTOs públicos. Os módulos continuam sem compartilhar entidades ou acessar repositories alheios. PaymentHistoryView e RefundHistoryView são projeções fechadas internas; o SQL financeiro lê os campos da resposta, sem referência técnica do processador ou versão. Nenhuma entidade/proxy é serializada na API. Listas de pedidos permanecem resumos sem itens; o detalhe usa o EntityGraph já existente.

Specifications montam somente filtros informados. Não adicionamos biblioteca de consultas, índice ou migração: os índices anteriores atendem alguns caminhos de criação/titular/pagamento. Busca contém com lower/LIKE, novas ordenações, contagem e offsets grandes podem custar scans/sorts; tamanho da página limita a resposta, não o esforço total do banco. Medir volume/planos antes de criar índices adicionais ou busca especializada.

Paginação não congela os dados entre chamadas: compras, cancelamentos ou estornos novos podem mudar posições/contagens entre páginas. Histórico não é auditoria inviolável nem conciliação bancária. Retenção, extrato global, exportação, cursor e consistência entre recursos exigem requisitos próprios. Decisão completa: [ADR 0012](docs/adr/0012-consultas-filtros-e-historico-financeiro.md).

## Concorrência: revisão e alternativas — etapa 12

Mantemos READ_COMMITTED, bloqueios pessimistas antes da validação do lote e @Version como proteção complementar. O protocolo já usado por catálogo/estoque/compra/cancelamento não precisou de alteração nesta etapa. Novos testes estão em `src/test/java/com/alphaz/orderflow/order/ConcurrencyIntegrationTests.java`; usam PostgreSQL real, schema aleatório próprio e `pg_blocking_pids` para confirmar esperas.

Compra bloqueia todos os produtos em ordem textual de UUID antes de revalidar atividade/saldo e persistir pedido/pagamento. Cancelamento bloqueia pedido existente, pagamento e depois o lote de produtos ordenado. A compra cria seu pedido novo, sem inverter o lock de um pedido antigo. Índices/FKs/outros fluxos podem acrescentar locks implícitos: essa disciplina reduz ciclos conhecidos e não promete eliminar todo deadlock.

Retorno de método interno e flush não liberam locks de uma transação externa ainda aberta. Eles duram até o commit/rollback externo; uma leitura comum em outra conexão continua vendo o saldo confirmado anterior. Outro produto pode ser movimentado enquanto a linha disputada está bloqueada. O teste parametrizado mostra tanto commit quanto rollback depois de a compra/cancelamento interna já ter retornado.

Timeout no segundo produto de uma compra/cancelamento precisa desfazer todos os efeitos locais e liberar também os locks anteriores. O limite de cinco segundos é por aquisição, não prazo total do lote, da chamada financeira ou da requisição; espera por conexão no pool é outra fila. Conflitos continuam com Problem Details 409 e sem retry automático. Nova tentativa requer consultar/reconciliar o resultado e respeitar o contrato de idempotência da operação.

Comparamos três estratégias:

- **Pessimista:** espera antes de alterar o produto; facilita coordenar saldo, atividade, preço e lote. Custa contenção e conexão ocupada. É a escolha mantida na V1.
- **Otimista:** @Version rejeita a gravação antiga; evita bloqueio explícito antecipado e pode servir quando conflitos são raros. Exige descartar trabalho perdedor e não executar um efeito externo irreversível antes de resolver a disputa. Uma política de repetição precisa de transações novas e limite.
- **UPDATE condicional:** `UPDATE ... SET available_quantity = available_quantity - 1, version = version + 1 WHERE id = ? AND active AND available_quantity >= 1` pode resolver um decremento simples em um comando. Também adquire lock, espera e reavalia a condição depois da espera. Zero linhas não explica sozinho se faltou produto, atividade ou saldo. Lote, snapshots, versão/datas e contexto JPA ainda exigem coordenação. O experimento fica somente no teste, sem criar uma compra comercial ou novo repository de produção.

Outro experimento usa SQL em ordem invertida deliberadamente, somente no schema de teste, para produzir deadlock: um participante recebe SQLSTATE 40P01 e sua transação inteira é desfeita. Verificamos a tradução pelo Spring e o handler 409 existente; não adicionamos endpoint adverso para provocar deadlock em produção.

Esses cenários verificam invariantes, não capacidade de produção. Antes de trocar a estratégia, medir tempo de transação, espera por lock/pool, conflitos, deadlocks e carga representativa. Não há promessa de justiça, p95/p99 ou throughput. Chamadas de provedor externo lentas prolongariam locks e não seriam desfeitas pelo rollback: V2 exige reservas com estado/expiração, resultados financeiros desconhecidos e reconciliação. Decisão, alternativas e critérios de revisão: [ADR 0013](docs/adr/0013-revisao-do-protocolo-de-concorrencia.md).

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

Flyway é o único mecanismo que altera o schema. Hibernate usa `ddl-auto=validate`; Open Session in View e scripts automáticos `schema.sql`/`data.sql` ficam desativados. V1 cria usuários/índice; V2 adiciona `enabled`; V3 cria produtos, preço e versão; V4 adiciona saldo disponível e CHECK não negativo; V5 cria pedidos e itens históricos; V6 cria pagamentos e tentativas de estorno; V7 cria o registro de idempotência de compra. `flyway_schema_history` registra a aplicação. Migrações aplicadas devem ser preservadas; alterações recebem novos arquivos.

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

## Validação da etapa 7 — 2026-12-18

- `clean verify` aprovado: 133 testes, sem falhas, erros ou ignorados; 111 anteriores e 22 novos de pedidos. Stack mantida, sem novas dependências.
- Pedido/itens persistidos com total/subtotais exatos; nome/preço históricos preservados após alteração/desativação do catálogo. Total máximo de 100 itens com preço/quantidade máximos também persistiu corretamente.
- JWT/filtros reais: cliente consulta apenas sua conta, tentativa de selecionar titular alheio por parâmetro não muda o resultado, UUID alheio recebe 404 e ADMIN consulta terceiros apenas pelas rotas administrativas.
- Transições válidas/invalidas, datas e estado terminal verificados. Confirmação com entidade antiga não sobrescreveu cancelamento já confirmado. Falha após flush desfez pedido e itens; escrita sem transação externa foi recusada.
- FKs, CHECKs, contratos paginados, documentação e ausência de endpoint de escrita validados. Testes mutáveis de pedidos usam schema aleatório próprio e só os serviços públicos de outros módulos para preparar usuários/produtos.
- JAR por HTTP real: consultas própria/administrativa 200; pedido alheio 404; cliente em rota administrativa 403; página inválida 400; criação via HTTP negada. Preço histórico permaneceu 10,00 após catálogo passar para 25,00 e produto ser desativado.
- V5 aplicada em `public`. Fixtures de pedidos do probe foram inseridas por SQL somente em seu schema temporário; não são compras nem ficaram no desenvolvimento. Schemas temporários removidos e PostgreSQL parado normalmente, com volume preservado.

Evidências locais: `.maven-cache/stage7-orders.log`, `.maven-cache/stage7-build.log`, `.maven-cache/stage7-http-startup.log` e `.maven-cache/stage7-public-startup.log`. Use `clean verify` com PostgreSQL ativo; a validação desta máquina utilizou `--offline` e cache já preenchido, como na etapa 6.

## Validação da etapa 8 — 2026-12-18

- `clean verify` aprovado: 162 testes, sem falhas, erros ou ignorados; 133 anteriores e 29 novos. Stack/dependências mantidas.
- Quatro combinações do simulador testadas pela interface. Dois testes adicionais comprovaram a configuração/injeção real do Spring e registros no PostgreSQL, sem mock: cobrança recusada e estorno aprovado de uma cobrança preparada como fixture.
- 23 casos de integração com `@MockitoBean` controlaram resultados/falhas da interface: aprovação, recusa persistida, repetição, valor divergente, elegibilidade e estorno integral com referência original. Pedido e estoque permaneceram sob responsabilidade dos seus módulos.
- Disputas reais confirmadas por `pg_blocking_pids`: somente uma chamada ao processador para cobrar o mesmo pedido e somente um estorno aprovado após chamadas concorrentes. Timeout não criou tentativa. Índice parcial, unicidade, FKs e CHECKs foram exercitados também por SQL.
- Falhas inesperadas/resultado nulo e erro posterior ao flush desfizeram registros locais. Os testes não afirmam desfazer efeitos de um provedor externo. As operações exigiram transação externa e recusas comerciais permaneceram como resultados.
- V6 aplicada em `public`; JAR iniciou validando o schema. HTTP real confirmou 403 para rotas financeiras avulsas, OpenAPI sem essas rotas e consultas de pedidos/titularidade/histórico preservadas. Operações financeiras foram verificadas por integração, pois ainda não existe fluxo de compra HTTP.
- Schemas temporários removidos, nenhum pagamento/estorno de validação deixado no desenvolvimento; PostgreSQL parado com volume preservado.

Evidências locais: `.maven-cache/stage8-payments-fixed.log`, `.maven-cache/stage8-build.log`, `.maven-cache/stage8-http-startup.log` e `.maven-cache/stage8-public-startup.log`. A primeira execução identificou uma falha na preparação dos mocks, corrigida antes da validação final. Use `clean verify` com banco ativo; esta máquina reutilizou cache preenchido com `--offline`.

## Validação da etapa 9 — 2026-12-18

- `clean verify` aprovado: 197 testes, sem falhas, erros ou ignorados. São 162 anteriores, 34 casos de compra e um fluxo de compra recusada com simulador real configurado. Nenhuma nova dependência.
- Compra completa verificou autenticação/titularidade, preço/total do banco, snapshots, saldo e persistência conjunta. Recusa preservou pagamento/pedido cancelado e devolveu unidades; erro do processador e falha posterior ao pagamento/flush desfizeram todos os registros e a chave.
- Validação cobriu chave ausente/inválida, DTOs, produtos repetidos, quantidades/JSON inválidos, preço/titular indevidos, limite de 100 itens e quantidade máxima. Produtos ausentes/inativos/sem saldo não deixaram compra parcial.
- Reenvio retornou o mesmo body/Location, inclusive após preço/nome/atividade mudarem, sem nova cobrança. Mesma chave com conteúdo diferente recebeu 409; mesma chave entre usuários foi independente e chaves distintas geraram compras distintas.
- PostgreSQL real, com espera conferida por `pg_blocking_pids`: mesma chave simultânea com uma cobrança, conteúdo divergente após espera, última unidade entre compradores, espera seguida de rollback do primeiro, timeout 409 e preço/nome revalidados após alteração administrativa.
- Timeout JDBC inicialmente chegou como SQLSTATE 55P03 não classificado. O repository agora o traduz, junto ao deadlock de lock, sem converter erros SQL não relacionados. A validação final comprovou 409 e replay posterior. Comparação monetária em teste considera valor numérico, não escala do parser JSON.
- JAR por HTTP real: compra aprovada 201, replay 201/body idêntico, quantidade diferente na mesma chave 409, compras simultâneas na mesma chave sem duplicação, recusa 201 com pedido CANCELED/pagamento DECLINED e saldo reposto. Header ausente 400, sem login 401 e OpenAPI 200. O probe confirmou dois pedidos aprovados, um recusado e três recibos.
- V7 aplicada em `public`. Schemas temporários removidos, nenhum recibo de validação deixado no desenvolvimento; PostgreSQL parado com volume preservado.

Evidências locais: `.maven-cache/stage9-purchase-fixed.log`, `.maven-cache/stage9-build.log`, `.maven-cache/stage9-approved-startup.log` e `.maven-cache/stage9-declined-startup.log`. Use `clean verify` com PostgreSQL ativo; nesta máquina foi usado cache preenchido com `--offline`. O probe usa produtos/contas temporários e a própria API de compra, sem inserir pedidos financeiros por SQL.

## Validação da etapa 10 — 2026-12-18

- `clean verify` aprovado: 219 testes, sem falhas, erros ou ignorados; 197 anteriores e 22 novos de cancelamento. Sem dependências, tabelas ou migrações novas.
- Cancelamento por titular e ADMIN, 404 para pedido alheio, 403 para cliente em rota administrativa, 401 sem token e 400 para ID inválido. O corpo não permite selecionar outro titular/valor.
- Sucesso devolveu todas as unidades e estornou o valor original; repetição retornou o estorno existente sem mudar saldo/data. Produto desativado recebeu unidades. Recusa persistiu a tentativa mantendo CONFIRMED/saldo; nova solicitação pôde aprovar e repetições posteriores não duplicaram efeitos.
- Pendência, pagamento ausente/recusado, exceção do processador e overflow tratados. Falha provocada após devolução e flush real desfez estorno e alterações de estoque; o spy da simulação foi configurado no alvo do proxy para manter a transação real no fluxo.
- Concorrência real conferida por `pg_blocking_pids`: titular/ADMIN simultâneos, recusa seguida de aprovação, pedidos com produtos compartilhados, compra disputando saldo com cancelamento e timeout 409 sem tentativa financeira.
- O recibo idempotente da compra permaneceu byte a byte original, enquanto GET do pedido mostrou CANCELED; não houve reabertura nem cobrança no replay.
- JAR por HTTP: recusa manteve CONFIRMED e saldo reduzido; nova tentativa com simulador aprovando estornou valor original e retornou estoque de produto desativado. Repetição/simultaneidade usaram o mesmo estorno; ADMIN cancelou pedido de cliente. Probe confirmou três pedidos cancelados, três estornos aprovados e uma recusa, sem saldo duplicado. OpenAPI 200 com as duas rotas.
- Schemas temporários removidos, nenhum estorno de validação deixado no desenvolvimento; PostgreSQL parado e volume preservado. As sete migrações permaneceram válidas.

Evidências locais: `.maven-cache/stage10-cancellation-fixed.log`, `.maven-cache/stage10-build.log`, `.maven-cache/stage10-refused-startup.log` e `.maven-cache/stage10-approved-startup.log`. Use `clean verify` com banco ativo; nesta máquina foi usado cache preenchido com `--offline`.

## Validação da etapa 11 — 2026-12-18

- `clean verify` aprovado: 255 testes, sem falhas, erros ou ignorados; 219 anteriores e 36 novos. Nenhuma dependência, versão ou migração alterada.
- Filtros combinados do catálogo, preço/nome literal (incluindo %, _ e barra invertida), atividade administrativa, ordenação, desempate e paginação verificados. Query string não libera produtos inativos ao cliente comum.
- Pedidos filtrados por estado/período e titular administrativo. Intervalo usa início inclusivo/fim exclusivo; fusos equivalentes selecionam os mesmos instantes. Enum, intervalo, UUID e tamanho inválidos receberam 400. Filtros não substituem o titular autenticado.
- Histórico de cobrança original e estornos aprovados/recusados preservou valores e datas sem referência técnica do processador. Pedido alheio/inexistente recebeu 404; perfil e autenticação permaneceram obrigatórios. Pedido próprio sem pagamento tem 404 no pagamento e página vazia de estornos.
- Estatísticas do Hibernate: páginas de 2 e 20 estornos tiveram igual quantidade de consultas, sem carregar entidades financeiras/pedido ou coleções de itens. Listagem de pedidos não fez fetch de coleções. A evidência afasta N+1 nesses caminhos; não mede capacidade comercial nem congela páginas entre chamadas.
- JAR por HTTP real: filtros de catálogo/pedidos, histórico de pagamento/estornos e administração retornaram 200; filtros inválidos 400, consulta financeira alheia 404 e cliente em rota administrativa 403. OpenAPI apresentou os novos filtros e endpoints. Recusa seguida de aprovação e cancelamentos simultâneos preservaram estoque, estorno único e recibo original da compra.
- Probe conferiu três pedidos cancelados, três estornos aprovados e uma recusa; estoque final 5 no produto desativado e 4 no ativo. Schema temporário removido, nenhum schema de teste restante e sete migrações válidas em public. PostgreSQL parado normalmente, preservando o volume.

Evidências locais: `.maven-cache/stage11-history.log`, `.maven-cache/stage11-build.log`, `.maven-cache/stage11-public-startup.log`, `.maven-cache/stage11-refused-startup.log` e `.maven-cache/stage11-approved-startup.log`. Probe local em `.maven-cache/verify-stage11.ps1`, com contas temporárias e operações pela API. Use `clean verify` com banco ativo; nesta máquina foi reutilizado cache preenchido com `--offline`.

## Validação da etapa 12 — 2026-12-19

- `clean verify` aprovado: 265 testes, sem falhas, erros ou ignorados; 255 anteriores e 10 novos casos de concorrência. Código de produção, stack, schema e endpoints mantidos.
- Retorno de serviço interno e flush não liberaram o lock antes do fim da transação externa. Commit/rollback tiveram saldos e registros comerciais esperados; leituras comuns viram apenas os dados confirmados e produto independente pôde ser movimentado.
- Compras de dois produtos em ordem inversa aguardaram no PostgreSQL e produziram um vencedor para a última unidade de cada. Oito compras distintas disputando saldos três/cinco produziram três aprovações, cinco conflitos e saldos zero/dois, sem registros comerciais parciais.
- Compra aguardando devolução de dois produtos usou apenas estoque confirmado: cancelamento com commit liberou a compra; rollback manteve saldo anterior e recusou-a. Pagamentos/estornos/estados foram conferidos no banco.
- Timeout no segundo produto recebeu Problem Details 409. Na compra, não houve chamada ao processador nem chave/pedido parcial; no cancelamento, houve uma simulação de estorno, cujo registro local foi desfeito. Locks anteriores de produto/pedido/pagamento foram liberados e a nova tentativa funcionou. Isso não promete desfazer um estorno externo.
- Deadlock deliberado por SQL fora da ordem do protocolo abortou um participante com SQLSTATE 40P01, sem incremento parcial; o outro confirmou. Verificadas tradução pelo Spring e resposta do handler 409, sem criar endpoint adverso. UPDATE condicional de laboratório afetou uma linha e depois zero após espera, demonstrando reavaliação sem substituir o fluxo comercial.
- JAR por HTTP com simulador real: oito compras distintas de dois produtos em ordens alternadas, três respostas 201 e cinco 409. Seis cancelamentos concorrentes dos três pedidos retornaram 200, com três IDs únicos de estorno e saldos restaurados para três/cinco. As chamadas HTTP foram sobrepostas; a confirmação explícita de espera por lock está nos testes com `pg_blocking_pids`.
- SQL confirmou três pedidos cancelados, três pagamentos aprovados, três estornos aprovados e três recibos. Schema do probe removido, nenhum schema temporário restante e sete migrações válidas em public. PostgreSQL parado normalmente com volume preservado.

Evidências locais: `.maven-cache/stage12-concurrency.log`, `.maven-cache/stage12-build.log`, `.maven-cache/stage12-http.log` e `.maven-cache/stage12-http-startup.log`. Probe em `.maven-cache/verify-stage12.ps1`, somente com contas/produtos temporários e fluxos da API. Para executar apenas o aprofundamento com PostgreSQL ativo: `.\mvnw.cmd -Dtest=ConcurrencyIntegrationTests test`. Nesta máquina, a execução usou cache preenchido com `--offline` e repository isolado. Esses testes não são benchmark de carga nem prova de ausência universal de deadlocks.
