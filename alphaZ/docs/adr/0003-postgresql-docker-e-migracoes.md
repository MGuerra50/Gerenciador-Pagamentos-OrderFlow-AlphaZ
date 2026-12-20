# ADR 0003 — PostgreSQL local, Docker Compose e migrações

Data: 2026-12-15. Situação: aceita para a etapa 2.

## Problema

Precisamos de um banco relacional reproduzível, que preserve dados entre execuções e permita evoluir o schema sem mudanças implícitas. O ambiente já possui Docker Engine e Compose no Ubuntu/WSL, enquanto a aplicação Java é executada no Windows.

## Alternativas

- PostgreSQL instalado diretamente: funciona, mas configuração e versões dependem da máquina e podem conflitar com outros projetos.
- PostgreSQL em Compose: descreve versão, portas, volume e prontidão, aproveitando o Docker existente.
- H2 ou outro banco em memória: inicia rapidamente, mas não reproduz fielmente SQL, tipos e locks do PostgreSQL.
- Hibernate gerando/atualizando tabelas: conveniente em protótipos, mas não registra uma sequência revisável das mudanças.
- Flyway ou Liquibase: ambos versionam mudanças; Flyway com SQL atende à V1 sem introduzir formatos de changelog adicionais.

## Decisão e justificativa

Usar a imagem oficial `postgres:18.7-bookworm`, com porta publicada somente em `127.0.0.1`, usando 5433 no host e 5432 no container. A versão 18 tem suporte declarado pelo Flyway; a imagem fixa a versão menor e a distribuição, evitando a mudança involuntária de versão principal de `latest`. Tags não equivalem a imagens imutáveis por digest; atualizações continuarão exigindo verificação.

O serviço `postgres` participa da rede padrão do projeto Compose `orderflow`. O volume nomeado `postgres_data` fica montado em `/var/lib/postgresql`, conforme a estrutura das imagens PostgreSQL 18+. O healthcheck usa `pg_isready`; ele indica prontidão do servidor, não que credenciais JDBC, migrações e regras comerciais estejam corretas.

Usar Spring Data JPA/Hibernate, driver JDBC do PostgreSQL, `spring-boot-starter-flyway` e módulo `flyway-database-postgresql`. As versões vêm do parent do Spring Boot, sem overrides. No Boot 4, incluir o starter de Flyway garante também a integração de autoconfiguração, além do mecanismo de migração.

Flyway será o único responsável pelas alterações de schema. Hibernate usará `ddl-auto=validate`; inicialização por `schema.sql`/`data.sql` fica desativada. Desabilitar Open Session in View para que o acesso a dados seja resolvido nos serviços/transações, sem depender de consultas tardias na resposta HTTP. O comando destrutivo `clean` do Flyway fica desabilitado.

Ainda não criar tabelas de domínio nem migrações artificiais. Flyway prepara seu histórico; a primeira migração SQL de negócio será criada com usuários, na etapa 3, em `src/main/resources/db/migration`, seguindo `V1__descricao.sql`. Migrações aplicadas não devem ser reescritas: alterações posteriores recebem novos arquivos.

O Compose lê `.env`; a aplicação o importa como properties com indicação de extensão, permitindo usar o mesmo arquivo local. Credenciais ficam fora do versionamento; `.env.example` contém somente placeholders. Variáveis de ambiente do processo podem sobrescrever os valores locais. O arquivo compartilhado deve usar valores simples, sem sintaxe de shell ou interpolação entre variáveis; senhas locais geradas usam caracteres hexadecimais para evitar diferenças de parsing.

O teste de contexto passa a abrir uma conexão PostgreSQL real e conferir o schema de teste `orderflow_test`. O perfil `test`, disponível somente em recursos de teste, direciona Flyway, Hibernate e as conexões para esse schema, separando-o do `public` usado no desenvolvimento. Nesta etapa não existem testes que alterem dados de negócio. Testcontainers permanece planejado para automatizar o ciclo de vida e reforçar isolamento; antes de adicionar testes mutáveis, revisar isolamento e limpeza.

## Vantagens e garantias esperadas

Configuração compartilhável, dados fora do ciclo de vida do container e schema com histórico versionado. Validação do Hibernate permite detectar divergências nos mapeamentos existentes sem tentar corrigi-las automaticamente. Conexão real evita uma falsa aprovação baseada somente em mocks ou banco substituto.

## Desvantagens e limitações

Requer Docker ativo e downloads iniciais. No ambiente atual, manter um terminal WSL ativo enquanto o banco é utilizado; serviços systemd sozinhos não garantem que a distribuição fique ativa. O teste exige o banco do Compose disponível e não tem ainda um banco descartável por execução; schemas compartilham servidor e usuário, portanto o isolamento é parcial e não há garantia de execução paralela independente.

O usuário inicial criado pela imagem é administrativo e será usado também pela aplicação local. Isso simplifica o ambiente didático, mas uma operação comercial deve separar privilégios de aplicação e migração. `.env` é configuração local, não um cofre de segredos; administradores da máquina/Docker podem inspecionar o ambiente do container. A conexão local não representa uma configuração TLS de produção.

Variáveis `POSTGRES_*` inicializam o banco apenas quando o volume está vazio. Alterar a senha no `.env` não altera automaticamente o usuário de um banco já inicializado. Volumes não substituem backups; remover o volume perde os dados. Uma troca de versão principal do PostgreSQL exige planejamento de migração, não apenas trocar a tag.

## Quando reconsiderar

Testes que alterem dados, CI, execução paralela ou banco remoto exigem isolamento e provisionamento mais fortes. Produção exige credenciais com menor privilégio, backups e restauração verificados, segredos adequados e segurança de rede. Volume de dados, disponibilidade e carga podem motivar banco gerenciado e nova estratégia operacional.

## Validação

Compose validado e PostgreSQL 18.7 saudável. As versões gerenciadas resolvidas foram Hibernate 7.4.15.Final, Flyway 12.11.0 e driver JDBC 42.7.14. `clean verify` passou com uma conexão real no schema `orderflow_test`; o JAR também iniciou com o histórico Flyway em `public` e respondeu HTTP.

Dados temporários sobreviveram à recriação efetiva do container. Inicialização com banco inacessível e com uma migração SQL propositalmente inválida em schema exclusivo falhou como esperado. Os schemas temporários foram removidos, e o banco foi parado preservando o volume. Resultados e localização dos logs estão no README. Ainda não existem entidades ou migrações de negócio para validar mapeamentos, alterações de domínio ou atomicidade comercial.

Fontes consultadas em 2026-12-15: [inicialização do banco no Spring Boot](https://docs.spring.io/spring-boot/how-to/data-initialization.html), [suporte PostgreSQL do Flyway](https://documentation.red-gate.com/flyway/reference/database-driver-reference/postgresql-database), [imagem oficial PostgreSQL](https://github.com/docker-library/docs/blob/master/postgres/README.md) e [política de versões PostgreSQL](https://www.postgresql.org/support/versioning/).

Evolução na etapa 3: os testes mutáveis de cadastro usam um schema aleatório por execução, com verificação antes da limpeza e remoção ao final. A migração V1 já cria usuários. O servidor continua compartilhado; veja as garantias e limitações atualizadas no [ADR 0004](0004-cadastro-e-protecao-de-senhas.md).
