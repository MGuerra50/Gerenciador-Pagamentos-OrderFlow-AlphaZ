# ADR 0017 — Container da API, prontidão e persistência

Data: 2026-12-20. Situação: aceita, etapa 16.

## Problema e alternativas

Executar apenas o banco em Docker ainda exigia JDK/configuração local para demonstrar a API. Copiar um JAR do host seria simples, mas poderia estar desatualizado. Uma imagem única com Maven/JDK teria ferramentas/fontes desnecessárias no runtime. Usar apenas estado running ou pg_isready não comprovaria prontidão da API. Um endpoint próprio de saúde duplicaria recursos estabelecidos de lifecycle/indicadores.

## Decisão e justificativa

Build em duas etapas: maven:3.10.2-eclipse-temurin-25 compila o código e eclipse-temurin:25-jre executa somente o JAR. Major Java 25 coincide com o pom. Imagens oficiais verificadas antes do build; os tags podem receber patches, então registrar digests/versão da execução e reconstruir conscientemente. Cache BuildKit reduz downloads; copiar pom antes de fontes permite reaproveitar dependências. Testes executam antes no CI, fora do build da imagem, pois necessitam Docker/Testcontainers.

.dockerignore funciona como lista permitida: pom e src/main, excluindo também PEM/KEY/.env. Segredos não entram no contexto nem nas camadas. Runtime usa usuário 10001, raiz somente leitura, /tmp temporário, capabilities removidas e no-new-privileges. Chaves entram por secrets de arquivo somente leitura. PrepareLocal usa APIs do JDK para gerar ambiente/chaves e preserva arquivos existentes; permissões e limites POSIX/Windows são documentados em CONTAINERS.md.

Compose conecta API a postgres:5432 pela rede do projeto, publica apenas loopback e preserva o volume PostgreSQL. API aguarda banco healthy. Actuator, gerenciado pelo Boot, fornece readiness com readinessState/db e liveness sem dependência do banco. Expor somente health, sem details/components, com regras GET explícitas; outros endpoints permanecem negados. Curl verifica readiness no healthcheck da API. Flyway/Hibernate continuam validando schema no boot.

## Caso comercial e garantias

Outro desenvolvedor sobe o mesmo ambiente, cadastra cliente, provisiona ADMIN explicitamente e demonstra compra/cancelamento com dados persistidos. O smoke cria projeto/portas/credenciais/volume próprios, usa HTTP real, verifica replay e valor histórico, recria API/DB preservando o volume e consulta os mesmos dados. Na queda do banco, readiness é 503 e liveness continua 200; após retorno, readiness se recupera.

## Vantagens, desvantagens e limites

Ambiente reproduzível sem JDK no host, menor runtime e separação de build/execução. Não embutimos credenciais ou reutilizamos banco do usuário na demonstração. Contexto por lista permitida e healthchecks são verificáveis.

O custo é imagem/download/cache, ferramenta curl e configuração de arquivo/rede/volume. Actuator acrescenta dependência para um problema concreto de prontidão. Saúde não é promessa sobre a próxima operação; depende de prazos e pool. Compose local não implementa alta disponibilidade, backup, TLS público ou recuperação completa. Secrets de arquivo não são cofre; administrador do Docker controla ambiente/mounts. Credencial PostgreSQL do container local é também a proprietária que aplica migrations; produção exigiria privilégios e operação separados.

## Quando reconsiderar

Requisitos de implantação real, backup/restauração, gestão central de segredos, escala ou observabilidade justificam outro desenho operacional. Medir antes de alterar recursos, pool e prazos. Não confundir contêineres da V1 com microsserviços: a aplicação segue monólito modular e um banco.

## Validação

Imagem construída; usuário final 10001:10001 conferido. Smoke HTTP passou em ambiente temporário: compra/replay, conflito, soft delete, estorno pelo valor original, recriação de containers com dados/recibo preservados e readiness 503/liveness 200 durante falha do banco, seguida de recuperação. Seu projeto/volume foram removidos ao final; volume de desenvolvimento preservado. Logs locais em .maven-cache/stage16-image-build.log e stage16-compose-smoke.log.

Referências: [ordem de inicialização Compose](https://docs.docker.com/compose/how-tos/startup-order/), [endpoints Actuator](https://docs.spring.io/spring-boot/reference/actuator/endpoints.html) e [secrets Compose](https://docs.docker.com/compose/how-tos/use-secrets/).
