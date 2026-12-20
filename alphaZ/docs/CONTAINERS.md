# API e PostgreSQL no Docker

Execute os comandos a partir de alphaZ. Requisitos: Docker Engine/Compose e internet no primeiro build. Com Docker acessível no terminal, não é necessário instalar outro engine. No Windows desta máquina, use `wsl -d Ubuntu --` antes de comandos docker ou execute um terminal Ubuntu na pasta do projeto.

## Preparação

Com JDK 25:

```powershell
java scripts/PrepareLocal.java
```

Somente Docker no WSL:

```powershell
wsl -d Ubuntu -- bash scripts/setup.sh
```

Com Docker nativo no PowerShell e sem JDK no host:

```powershell
docker run --rm --mount "type=bind,source=$($PWD.Path),target=/workspace" --workdir /workspace maven:3.10.2-eclipse-temurin-25 java scripts/PrepareLocal.java
```

PrepareLocal cria .env com senha aleatória e par RSA em .secrets, preserva arquivos já existentes e recusa par incompleto. Não imprime segredos. A geração usa APIs estabelecidas do JDK, sem algoritmo próprio. Não sobrescreva as chaves para resolver uma falha de configuração: isso invalida tokens emitidos com o par antigo.

Em POSIX, .env fica 0600 e .secrets 0700. Os PEMs ficam legíveis para o usuário não root do container por bind de secret; o diretório de origem 0700 impede travessia por outros usuários do host. Compose local usa arquivos montados, não um cofre criptografado; modo/UID declarado de secret não é aplicado como cópia a um arquivo bind. No Windows, acesso depende das ACLs do diretório, que o helper não reconfigura. Mantenha .secrets em local privado.

## Subir e verificar

```bash
docker compose up --build --detach --wait
docker compose ps
docker compose logs --follow api
```

API em http://localhost:8080, Swagger em /swagger-ui/index.html e readiness em /actuator/health/readiness. API_PORT altera somente a porta publicada no host. PostgreSQL continua publicado em localhost:5433 para ferramentas locais; POSTGRES_PORT pode alterá-la. As portas ficam em 127.0.0.1.

Dockerfile usa Maven/JDK 25 para compilar e uma imagem JRE 25 para executar apenas o JAR. O build não executa a suíte porque o daemon de containers de teste não pertence ao build da aplicação; o workflow testa antes. O contexto é uma lista permitida de pom/src/main: .env, .secrets, caches, Git e fixtures não entram. DevTools e dependências test não integram o JAR executável de produção.

O runtime usa UID/GID 10001, filesystem somente leitura, /tmp temporário, sem capabilities extras e sem novos privilégios. As chaves são montadas somente leitura em /run/secrets. Curl executa a checagem HTTP local. Isso reduz privilégios, sem equivaler a isolamento contra um administrador do Docker.

## Rede e prontidão

Dentro da API, localhost é o próprio container. A URL JDBC usa postgres:5432, nome do serviço na rede Compose, independentemente da porta 5433 do host. Não trocar por localhost:5433 dentro do container.

depends_on service_healthy aguarda o healthcheck do PostgreSQL antes de iniciar a API. pg_isready não comprova sozinho migrações ou credenciais da aplicação: Flyway/Hibernate validam isso durante o boot. A API só fica healthy quando o endpoint readiness confirma estado da aplicação e conexão com o banco.

Liveness indica se a aplicação está viva, sem incluir banco; readiness inclui db. Na queda do banco, readiness responde 503 sem detalhes, enquanto liveness permanece 200. O pool/indicador pode aguardar timeout antes de concluir uma falha. Healthcheck tem prazos/repetições; não é garantia de que a próxima compra será bem-sucedida. Compose local marca unhealthy, mas não fornece orquestração de recuperação/alta disponibilidade por si só.

## Primeiro administrador

Inicie o ambiente. Com Docker nativo no PowerShell, execute uma vez usando variáveis do processo em vez de senha em argumentos:

```powershell
$env:ORDERFLOW_BOOTSTRAP_NAME = Read-Host 'Nome'
$env:ORDERFLOW_BOOTSTRAP_EMAIL = Read-Host 'E-mail'
$securePassword = Read-Host 'Senha' -AsSecureString
$env:ORDERFLOW_BOOTSTRAP_PASSWORD = [System.Net.NetworkCredential]::new('', $securePassword).Password
try {
    docker compose run --rm --no-deps -e ORDERFLOW_BOOTSTRAP_NAME -e ORDERFLOW_BOOTSTRAP_EMAIL -e ORDERFLOW_BOOTSTRAP_PASSWORD api --spring.profiles.active=bootstrap-admin --spring.main.web-application-type=none
} finally {
    Remove-Item Env:ORDERFLOW_BOOTSTRAP_NAME,Env:ORDERFLOW_BOOTSTRAP_EMAIL,Env:ORDERFLOW_BOOTSTRAP_PASSWORD
}
```

Com Docker somente no WSL, use o helper interativo, que solicita a senha sem exibi-la:

```powershell
wsl -d Ubuntu -- bash scripts/bootstrap-admin.sh
```

No terminal Linux, use `bash scripts/bootstrap-admin.sh`. Os -e sem valor encaminham variáveis existentes ao processo temporário; não inclua a senha na linha do comando. O provisionamento não promove CUSTOMER, não redefine senha nem cria administradores adicionais. Não existe administrador padrão.

## Parar, recriar e preservar dados

```bash
docker compose stop
docker compose up --detach --wait
docker compose down
```

stop para processos; down remove containers/rede e mantém o volume postgres_data. Recriar containers com o mesmo projeto/volume mantém usuários, pedidos, recibos e estornos. Não use down --volumes para manutenção comum: remove os dados. Alterar POSTGRES_PASSWORD em .env não redefine a senha de um banco já inicializado; planeje mudança de credencial/backup, sem apagar volume para contornar o erro.

Um backup só é confiável depois de testar restauração. Não há backup automático, TLS público, gestão de segredos de produção ou alta disponibilidade nesta V1. O volume não é uma cópia de segurança.

## Validação isolada

```bash
python3 scripts/smoke-compose.py --no-build
```

Usa projeto orderflow-smoke-<id>, portas aleatórias, segredos e volume próprios. Recria containers para verificar persistência e interrompe/retoma somente seu banco para verificar prontidão. Ao terminar, remove o próprio volume temporário. Não usa nem apaga o volume do projeto de desenvolvimento.
