# ADR 0018 — CI, documentação versionada e evolução por problemas

Data: 2026-12-20. Situação: aceita, etapa 17.

## Problema e alternativas

O projeto precisa ser avaliável por outra pessoa e detectar regressões sem depender de execução manual. Documentos ignorados pelo Git quebravam links do README em um clone. Publicar tudo indiscriminadamente poderia incluir arquivos pessoais/temporários. A V2 do diagrama sugere serviços/eventos/cache, mas essas tecnologias precisam de justificativas comerciais, não de adoção automática.

## Decisão e justificativa

Workflow GitHub Actions com checkout, JDK Temurin 25, Maven Wrapper fixado, PostgreSQL Testcontainers, build da imagem e smoke Compose. Somente contents:read; checkout não persiste credencial. Actions oficiais são fixadas por commit consultado nas refs públicas (checkout v6, setup-java v5, upload-artifact v6). Cache Maven e relatórios de teste de sete dias ajudam diagnóstico. Não há publicação de imagem, deploy, push automático ou uso de segredos do repositório.

Testar dentro do runner Linux com Docker disponível; sem banco serviço compartilhado ou senha real no CI. Helpers WSL não são exigidos no GitHub. A imagem final é construída depois da suíte. Smoke usa seu próprio projeto/volume e remove esses recursos, enquanto a API continua uma aplicação modular única.

O smoke usa Python 3 somente para automação HTTP/JSON e processos, com biblioteca padrão. Consideramos Bash com curl/jq e PowerShell; a alternativa escolhida evita duplicar essa verificação entre sistemas e não acrescenta framework/dependência ao backend Java. JDK 25 prepara os segredos efêmeros; no WSL sem Java o helper usa a imagem Maven.

Versionar somente plano e documentação selecionada: ADRs Markdown e guias públicos. .env/.secrets/cache/temporários continuam ignorados. Histórico de validação anterior vai para VALIDATION-HISTORY.md; README passa a apresentar o estado final e comandos atuais. Não apagar decisões anteriores ao consolidar a apresentação.

Consolidar limitações e hipóteses de evolução em V2-BACKLOG.md. O diagrama V1 permanece coerente com cadastro/auth, administração, compra, cancelamento e consulta. Uma recusa não é erro de sistema; repetir compra recupera recibo original; cancelamento é integral; histórico financeiro é por pedido. A parte V2 do desenho é uma hipótese, não arquitetura implementada.

## Vantagens, desvantagens e limites

Um clone inclui decisões/guias, usa ambiente de teste descartável e fornece demonstração reproduzível. O workflow verifica os principais artefatos sem publicar dados ou depender de credenciais reais. Fixar actions reduz alteração silenciosa; exige revisar atualizações explicitamente.

CI depende de disponibilidade de runner, rede, Maven Central e Docker Hub. Cache não substitui a origem confiável; tags de imagens podem mudar e precisam de manutenção. Testes/smoke não são certificação de segurança ou desempenho. A configuração foi preparada para o remoto existente, mas não houve push ou execução remota autorizada nesta etapa; registrar a validação local e essa distinção.

## Quando reconsiderar

Novos consumidores, SLA, volume/carga, retenção/auditoria ou integração financeira orientarão checks e arquitetura. Considerar scanner de dependências, validação formal de schemas, testes de restauração ou implantação apenas quando houver requisito e operação definidos. Revisar imagens/actions/BOM periodicamente. Não separar um módulo sem justificar ownership, fronteira, consistência e custo operacional.

## Validação

Workflow YAML, eventos, permissões, diretório e refs por SHA foram conferidos. Refs das três actions consultadas nos repositórios oficiais em 2026-12-20. Bash/Python passaram nas verificações de sintaxe; 26 documentos e seus links locais foram conferidos. O conjunto de 176 arquivos versionáveis não apresentou .env/PEM privado ou segredos locais conhecidos na comparação. Guias/ADRs/plano foram habilitados seletivamente no Git, mantendo arquivos privados ignorados.

Comandos equivalentes passaram localmente: clean verify em fonte limpa com Testcontainers (283 testes), build Docker e smoke completo com persistência/queda de banco. Runtime conferido sem Maven/javac, arquivos .env/chaves ou dependências test; JRE Temurin 25.0.5.1, UID 10001. Docker de desenvolvimento não foi recriado/apagado; seu volume permaneceu. Não houve push, deploy ou run remoto GitHub Actions, portanto não afirmamos validação desses serviços externos. Evidências em .maven-cache/stage15-clean-build.log, stage16-image-build.log, stage16-compose-smoke.log, stage17-delivery-check.log e stage17-runtime-check.log. Índice de decisões/apresentação em PORTFOLIO.md.

Referências: [checkout](https://github.com/actions/checkout), [setup-java](https://github.com/actions/setup-java), [upload-artifact](https://github.com/actions/upload-artifact) e [hardening de workflows](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions).
