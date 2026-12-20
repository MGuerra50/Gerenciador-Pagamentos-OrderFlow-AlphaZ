# Histórico de validação das etapas 1 a 14

Registro das execuções anteriores. Os comandos atuais estão no README e nos guias TESTING/CONTAINERS; referências a cache são evidências locais, não requisitos do projeto.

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

## Validação da etapa 13 — 2026-12-19

- Compra passou com 40 testes, sendo seis novos: JSON equivalente concorrente; mesmo UUID de chave entre titulares processando em paralelo; conteúdos equivalentes/divergentes aguardando a mesma chave; rollback externo depois de completar recibo; falha real adiada ao commit; remoção de chave por SQL demonstrando perda da proteção. Esperas foram confirmadas com `pg_blocking_pids` e os efeitos persistidos foram conferidos.
- Constraint trigger de falha foi criado somente no schema aleatório de teste, adiado até o commit e removido em finally. O recibo chegou a ser preenchido, mas o commit falhou: HTTP 500 genérico, saldo original e nenhum registro comercial/chave parcial. Nova tentativa concluiu; nenhuma migração/trigger de falha existe em produção.
- HTTP no JAR descartou o corpo de uma resposta 201 sem consumi-lo e reiniciou a API no mesmo banco, com simulador passando a recusar novas cobranças. Mesma chave/itens recuperou o recibo original aprovado com 201, Idempotency-Replayed true e Location original. O texto recebido foi idêntico ao `response_body` lido do PostgreSQL.
- Conteúdo incompatível recebeu 409; chave ausente 400. Cancelamento manteve replay original e GET atual CANCELED. Outra chave produziu compra recusada 201/DECLINED; replay dessa recusa também foi idêntico. SQL confirmou dois pedidos cancelados, duas cobranças (uma aprovada e uma recusada), um estorno aprovado e dois recibos. Produto terminou com cinco unidades, sem compra/cobrança adicional por replay.
- Protocolo de produção/stack/schema mantidos. Descarte do corpo simula resposta não aproveitada após confirmação, não todos os modos de falha de rede. Retenção sem limpeza permanece deliberada; rollback local não desfaz efeitos de provedor externo. Decisões e limites no ADR 0014.

Evidências locais: `.maven-cache/stage13-purchase.log`, `.maven-cache/stage13-14-build.log`, `.maven-cache/stage13-14-http.log`, `.maven-cache/stage13-14-first-startup.log` e `.maven-cache/stage13-14-restarted-startup.log`. Probe em `.maven-cache/verify-stage13-14.ps1`. O build conjunto das etapas 13/14 aprovou 277 testes, sem falhas, erros ou ignorados.

## Validação da etapa 14 — 2026-12-19

- Seis novos casos em ApiContractIntegrationTests comparam o conjunto de operações Spring/OpenAPI e conferem requisitos de segurança, media types/esquema de erros, respostas reais 400/401/403/404/409/406/415/500, headers de compra, replay versus estado atual e 204 sem corpo. Não foi adicionado um validador completo de schemas.
- A primeira execução mostrou que `type` não é enviado quando assume about:blank. Corrigimos schema e expectativa dos testes; mantivemos o runtime existente. Suite focada passou com 116 casos; `clean verify` conjunto passou com 277, sem falhas, erros ou ignorados. APIs utilizadas foram compiladas/executadas na stack existente, sem novas dependências ou migrações.
- JAR por HTTP confirmou as 24 operações documentadas, headers de compra, erros application/problem+json e corpo vazio no 204. Conferidos 400/401/403/406/409/415 e desafio Bearer; 404/500 foram exercitados por integração sem inserir endpoint artificial em produção.
- Imports de produção revisados: identity/inventory/payment dependem de shared; order usa shared e contratos inventory.api/payment.api; shared não importa domínios. Sem import de repositories/entidades alheios ou dependência circular observada. O guia docs/API-V1.md permite exercitar os fluxos com Swagger e explicita limitações comerciais/de compatibilidade.
- Schema do probe removido, nenhum schema temporário restante e sete migrações válidas em public. PostgreSQL parado normalmente com volume preservado. Alterações em produção desta etapa concentram documentação/anotações/OpenAPI; regras de negócio, handlers e permissões foram preservados.

Evidências locais: `.maven-cache/stage14-contract-fixed.log`, `.maven-cache/stage13-14-build.log`, `.maven-cache/stage13-14-http.log` e snapshot `.maven-cache/stage14-openapi.json`. Logs diagnósticos anteriores registram a correção da expectativa de type. Use `clean verify` com PostgreSQL ativo; nesta máquina foi usado cache preenchido com `--offline` e repository isolado.
