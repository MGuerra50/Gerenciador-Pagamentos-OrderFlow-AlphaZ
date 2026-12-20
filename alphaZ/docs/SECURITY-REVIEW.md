# Revisão de segurança da V1 — 2026-12-20

Escopo: código/configuração atuais, isolamento de dados, permissões, segredos/logs, integridade local e ambiente Docker/CI. Revisão defensiva com testes funcionais; não é pentest, auditoria regulatória ou pesquisa sobre fundamentos criptográficos. Não foi executado scanner completo de CVEs/DAST. Atualizações de dependências/imagens continuam uma responsabilidade de manutenção.

## Evidências e controles observados

- Cadastro público só cria CUSTOMER e rejeita campos não aceitos. Provisionamento do primeiro ADMIN exige CLI/profile explícito, sem endpoint público, senha padrão, promoção de cliente ou redefinição silenciosa. Concorrência no provisionamento é testada.
- Senha usa o encoder estabelecido do Spring; DTOs/retornos não expõem senha/hash. LoginResponse, LoginRequest, RegisterUserRequest e AdminBootstrapProperties têm representação redigida, coberta por teste. Logs de autenticação exercitados não contêm senha/token; o padrão web/security é INFO.
- JWT usa configuração RS256, par externo e validadores estabelecidos de tempo/issuer/audience/claims. Testes verificam o contrato configurado, sem alegar comprovação criptográfica. Perfil/estado atuais são consultados no banco a cada requisição: desativação/alteração de papel têm efeito nas próximas verificações. Não há login por cookie, Basic ou sessão de servidor; CSRF foi desabilitado para esta API Bearer sem credencial automática de cookie.
- Negação por padrão; clientes acessam seus próprios pedidos e financeiro. ADMIN consulta terceiros pelas rotas administrativas; query/body não escolhem outro titular. Os testes de pedido/histórico devem falhar se essa restrição for removida. API de cobrança/estorno avulsa não existe.
- Constraints, transações, locks e idempotência protegem os efeitos locais previstos. Credenciais não são entrada do payload canônico. A restrição única é no banco; SELECT inicial não é proteção suficiente. Raw SQL privilegiado pode burlar protocolo/retencão, conforme experimentos de teste.
- Erros têm formato consistente e falha inesperada retorna mensagem genérica, sem SQL/stacktrace/credencial. detail não é código estável. Headers de segurança e ausência de sessão são verificados. Swagger é público por decisão de demonstração e não contém tokens reais.
- Health público expõe somente status; env/configprops/metrics e subcaminhos não permitidos permanecem negados, inclusive para ADMIN. Readiness inclui banco; liveness não. Não expomos management amplo ou console de banco.
- Testes não usam o banco/senhas locais. Docker ausente falha, sem skip/fallback. Perfil test tem URL inválida por padrão e só recebe a conexão real da base Testcontainers. Schemas próprios têm guardas antes de exclusão de fixtures; não há limpeza genérica de public.
- Build Docker recebe apenas pom/main; não copia .env, PEM, Git, cache ou testes. Runtime não root e somente leitura; chaves montadas somente leitura. PostgreSQL/API publicados em loopback. CI usa permissões mínimas/actions fixadas e credenciais sintéticas na demonstração.

## Limitações explícitas

Não há rate limit/lockout contra abuso, confirmação de e-mail, recuperação de senha, refresh token, revogação individual por token ou rotação automática de chaves. Desativar conta invalida próximas requisições por consulta ao banco, mas não substitui desenho de sessão/rotação. Cadastro 409 permite inferir e-mail existente. Custo do encoder/pools/locks precisa de medição sob carga representativa.

HTTP local é para demonstração. Produção exige TLS, gestão/rotação de segredos, privilégios distintos para migrations/runtime, backup com restauração testada, acesso operacional e monitoramento/abuso. Env pode ser inspecionado por quem controla Docker; secrets de arquivo não são cofre. ACLs Windows não são reconfiguradas pelo helper. Não publicar .env, chaves, dumps ou relatórios com dados reais.

Teste com mock do processador não comprova efeito de um provedor externo. Não existem dinheiro real, conciliação, auditoria inviolável, regras fiscais ou estorno parcial. Rollback local não desfaz cobrança externa; V2 deve modelar resultado desconhecido e reconciliação. Pacotes Java não são barreira de segurança contra código confiado malicioso.

O socket Docker do helper de testes permite controle do engine: executar apenas fontes confiáveis. O CI executa verificações sem segredos de produção. Alterar logs para TRACE/DEBUG ou adicionar dumps de requisição requer nova revisão: não prometemos redaction universal de qualquer biblioteca/configuração.

## Resultado da revisão

Não foi identificado defeito material novo nos fluxos revisados que exigisse mudar as regras de compra/cancelamento. Foram fortalecidos isolamento dos testes, proteção contra fallback, regressões de redaction/headers e exposição mínima de saúde. Clean verify em cópia limpa passou com 283 testes. Imagem/smoke passaram, incluindo runtime UID 10001, ausência de segredos embutidos, persistência, prontidão e recuperação. Nos 176 arquivos versionáveis verificados não houve .env/PEM privado ou segredos locais conhecidos. A conferência se refere ao estado atual, não a todo o histórico Git nem a todos os formatos de segredo. Evidências nos logs locais stage15-clean-build, stage16-image-build, stage16-compose-smoke, stage17-delivery-check e stage17-runtime-check. Não usar este resultado como declaração de segurança absoluta.
