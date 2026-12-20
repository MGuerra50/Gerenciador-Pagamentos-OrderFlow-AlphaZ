# ADR 0016 — PostgreSQL descartável e revisão de segurança

Data: 2026-12-20. Situação: aceita, etapa 15.

## Problema e alternativas

Os testes anteriores comprovavam SQL/locks reais, mas dependiam do PostgreSQL e .env locais. Uma configuração errada poderia direcionar uma classe futura ao banco de desenvolvimento. H2 seria rápido, mas não reproduziria ON CONFLICT, advisory locks, índices parciais, SQLSTATE ou as esperas do PostgreSQL. Manter Compose compartilhado preservaria o acoplamento. Um PostgreSQL por teste/classe aumentaria o custo de inicialização sem necessidade: schemas já isolam as fixtures.

## Decisão e justificativa

Usar Testcontainers PostgreSQL 2.0.5, versão gerenciada pelo Boot 4.2.0, somente em test. PostgresIntegrationTest inicia postgres:18.7-bookworm uma vez por JVM e injeta URL/credenciais por DynamicPropertySource. As 13 classes Spring herdam a base, mantendo seus schemas/guardas/limpeza. Perfil test define uma URL de falha como proteção contra uma classe sem a base, em vez de herdar o banco de desenvolvimento. Sem Docker, a integração falha; não há skip silencioso nem fallback externo.

Manter mocks somente na fronteira financeira quando necessário provocar resultados/falhas. Repository, migrations, transações e banco continuam reais. ConfiguredSimulatorIntegrationTests e smoke HTTP usam a implementação real do simulador. Testes sem banco permanecem independentes de Spring/Docker. Não mudar a arquitetura da aplicação para viabilizar um teste.

Revisar permissões, titularidade, redaction, logs, chaves, integridade e configuração. Testes adicionais cobrem representação de objetos com credenciais, headers/sessão e saúde sem detalhes internos. Não tentar substituir revisão por quantidade de testes. Conclusões e limites em SECURITY-REVIEW.md; execução em TESTING.md.

## Garantias, vantagens e desvantagens

Banco de teste descartável, porta dinâmica e credenciais não relacionadas ao ambiente do usuário. A suíte pode executar sem .env/.secrets e comprova os mecanismos PostgreSQL usados em produção. A senha fixa da fixture existe somente no container efêmero, sem acesso a dados reais. Ryuk limpa recursos do Testcontainers ao encerrar a JVM; ele não gerencia o Compose de desenvolvimento.

O custo é exigir Docker, baixar imagens e manter tempo/recursos de integração. Na máquina atual, Docker existe somente no WSL; test-in-docker.sh executa Maven/JDK 25 num container irmão via socket local, sem abrir daemon TCP. Esse acesso é privilegiado e pressupõe código confiável. I/O de JARs via /mnt/c é mais lento; a validação limpa também usa filesystem Linux. O workflow usa JDK nativo no runner Linux e não precisa desse helper.

Classes executam sequencialmente, com concorrência controlada dentro de cada teste. Paralelismo entre classes exige dimensionar pools/banco e reavaliar prazos. Testes não comprovam capacidade comercial, ausência global de deadlocks ou segurança absoluta; revisão não inclui pentest, varredura CVE completa ou provedor real.

## Quando reconsiderar

Suíte mais lenta, maior paralelismo, múltiplos bancos, necessidade de testar upgrades ou novas integrações justificam dividir grupos/perfis/fixtures. Antes de alterar imagem PostgreSQL ou versões, repetir os cenários específicos do banco. Requisitos comerciais/operacionais orientarão controles de abuso, gestão de segredos, trilha de auditoria e operação de produção.

## Validação

Nove testes iniciais passaram no novo PostgreSQL, incluindo saúde e conexão. Depois, clean verify passou em cópia Linux limpa, sem .env/.secrets ou servidor de desenvolvimento: 283 testes, sem falhas, erros ou ignorados. Foram mantidos os 277 casos anteriores e adicionados quatro de redaction e dois de headers/saúde. Banco/portas foram fornecidos pelo Testcontainers; os cenários de locks, falhas e idempotência continuaram com PostgreSQL real. A execução usou Maven 3.10.2, Temurin 25.0.5.1 e dependências já baixadas, em 2min18s; isso não é benchmark da aplicação.

Relatórios finais e JAR foram copiados ao workspace; container/Ryuk não permaneceram ativos e o volume de desenvolvimento foi preservado. Verificação dos 176 arquivos versionáveis não encontrou PEM privado/.env nem os segredos locais conhecidos. Não foi varredura completa de histórico Git/CVEs. Evidências locais: .maven-cache/stage15-testcontainers-first.log, stage15-clean-build.log, stage15-clean-reports e stage17-delivery-check.log. Guias TESTING.md/SECURITY-REVIEW.md registram a estratégia e seus limites.

Referências: [módulo PostgreSQL](https://java.testcontainers.org/modules/databases/postgres/), [execução em containers irmãos](https://java.testcontainers.org/supported_docker_environment/continuous_integration/dind_patterns/) e BOM Spring Boot 4.2.0 do projeto.
