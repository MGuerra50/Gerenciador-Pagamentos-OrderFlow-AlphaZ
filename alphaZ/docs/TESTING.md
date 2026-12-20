# Estratégia de testes da V1

Requisitos: JDK 25, Docker acessível pelo processo Java e acesso inicial ao Maven Central/Docker Hub. Não é necessário iniciar Compose, preparar .env, usar chaves locais ou criar banco manualmente.

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd -Dtest=PurchaseIntegrationTests test
.\mvnw.cmd -Dtest=SimulatedPaymentProcessorTests,SensitiveDataTests test
```

Em Linux/macOS: `bash mvnw clean verify`. A terceira seleção só usa testes sem Spring/banco e pode executar sem Docker.

## Banco descartável

As 13 classes SpringBootTest estendem PostgresIntegrationTest. startDatabase inicia postgres:18.7-bookworm uma vez por JVM; configureDatabase fornece URL/usuário/senha dinâmicos ao Spring. A versão Testcontainers 2.0.5 vem do BOM do Boot 4.2.0, sem sobrescrita. Não existe fallback para o banco de desenvolvimento: sem Docker a integração falha. O perfil test usa URL inválida como proteção caso uma classe futura esqueça a base.

Cada classe mutável mantém seu schema aleatório, verifica current_schema antes de limpar fixtures e remove o schema ao final. OrderFlowApplicationTests usa o schema base isolado e apenas verifica conexão. O PostgreSQL inteiro é descartável; o Ryuk do Testcontainers remove seus recursos ao terminar a JVM. Não há volume nomeado de dados de desenvolvimento, reutilização experimental ou limpeza de recursos de outros projetos.

As classes executam sequencialmente. As disputas dentro dos testes usam transações/conexões distintas, latches e pg_blocking_pids para comprovar espera no servidor. Não habilitar paralelismo entre classes indiscriminadamente: multiplicaria pools, carga e interações com prazos dos testes. Prazos detectam travamentos; não são metas de latência ou benchmark.

JwtTestKeys gera chaves efêmeras para os testes. A configuração do banco vem da base, a de JWT desse helper e a do schema de cada classe, com responsabilidades distintas. Logs de teste usam INFO. Não publicamos chaves, senhas ou tokens nas evidências.

## Docker somente no WSL

Se o Docker estiver disponível apenas no Ubuntu/WSL, a JVM Windows não enxerga automaticamente o socket Linux. Execute a JVM de testes em uma imagem Maven:

```powershell
wsl -d Ubuntu -- bash scripts/test-in-docker.sh
```

O script usa Maven 3.10.2/Java 25, monta o diretório atual e o cache local, conecta o socket Docker e resolve o host dos containers irmãos. Não abre porta TCP do daemon. A montagem do socket concede controle do Docker ao executor: use apenas código/repositórios confiáveis. É uma opção para desenvolvimento, não um isolamento contra código de teste hostil.

O primeiro download é maior e acesso a muitos JARs em /mnt/c pode ficar lento. Usar filesystem Linux ou Maven nativo com Docker Desktop reduz esse custo. A validação final desta máquina também usa uma cópia Linux limpa, sem .env/.secrets, com o mesmo código e as dependências já baixadas. Não é requisito copiar o projeto para rodar os testes em outros ambientes.

## O que cada tipo comprova

- SimulatedPaymentProcessorTests: decisões determinísticas de cobrança/estorno. SensitiveDataTests: toString de objetos sensíveis não revela credenciais.
- Integração com Spring/PostgreSQL: migrations, índices/CHECKs/FKs, transações, rollback, locks, permissões, DTOs e respostas MVC. Repository/JPA/banco reais; os testes que controlam PaymentProcessor usam mock apenas na fronteira financeira.
- ConfiguredSimulatorIntegrationTests: usa o bean real configurado, sem mock do processador. Diferencia um teste de orquestração com falha controlada da validação do simulador real.
- ApiContractIntegrationTests: métodos/caminhos OpenAPI versus Spring, erros/media types, headers, estados, saúde sem detalhes internos e negação de endpoints de gestão.
- scripts/smoke-compose.py: HTTP real contra API/DB em containers, compra/replay/cancelamento, estoque histórico, recriação com volume preservado e prontidão durante falha/retorno do banco.

Mock de repository não demonstra comportamento de locks/SQL ou commit. Mock de pagamento permite provocar falhas locais, mas não demonstra interoperabilidade financeira externa. Testcontainers não substitui requisitos comerciais, análise de carga, auditoria regulatória ou revisão de segurança.

## Demonstração reproduzível

```bash
docker build --tag orderflow-api:local .
python3 scripts/smoke-compose.py --no-build
```

Esse script cria projeto/portas/credenciais/volume próprios, verifica os fluxos e remove somente seus recursos temporários. O volume de desenvolvimento não é usado. Python 3 e JDK 25 são usados pelo executor; sem Java no WSL, setup.sh usa a imagem Maven. --no-build requer a imagem já construída. Sem essa opção, o script faz o build.

## Limites conhecidos

Não há integração com adquirente real, carga comercial medida, testes de desastre/backup, garantia de ausência global de deadlock ou validação completa de JSON Schema. Testes de autenticação verificam o contrato da biblioteca/configuração; não constituem pesquisa criptográfica. Interrupção forçada do Docker pode impedir limpeza automática: examine rótulos Testcontainers/projeto temporário antes de remover recursos. Não use docker system prune ou down --volumes no projeto de desenvolvimento para limpar uma validação.

Os XMLs Surefire ficam em target/surefire-reports. Resultados anteriores estão em VALIDATION-HISTORY.md; decisão atual no ADR 0016.
