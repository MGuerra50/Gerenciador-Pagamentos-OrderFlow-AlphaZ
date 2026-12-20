# ADR 0015 — Contratos HTTP e documentação da V1

Data: 2026-12-19. Situação: aceita para a etapa 14.

## Problema e alternativas

A documentação cresceu junto aos domínios, mas faltavam respostas comuns, media types, headers e orientação clara para conflitos. Descrever todo erro em todo controller aumenta repetição; inferir indiscriminadamente respostas do ControllerAdvice pode atribuir conflitos a operações que não os produzem. Outro desenvolvedor precisa conseguir executar o fluxo sem depender da conversa do projeto.

Consideramos repetir anotações, manter um YAML manual separado, adotar geração/validação externa ou completar o OpenAPI gerado com uma customização pequena. Também reconsideramos um envelope universal de sucesso/erro. Optamos por springdoc já instalado, DTOs específicos e Problem Details existente, sem biblioteca nova, YAML concorrente ou mudança de envelope.

## Decisão e justificativa

ApiDocumentationCustomizer implementa OpenApiCustomizer da versão 3.2.1 já usada. Registra ApiProblem como descrição de ProblemDetail, não como novo DTO retornado em runtime. Completa respostas comuns conforme os parâmetros/corpo/segurança documentados, descreve application/problem+json em erros numéricos e WWW-Authenticate em 401. Regras comerciais específicas permanecem perto dos endpoints. Desativamos apenas a inclusão indiscriminada de respostas do ControllerAdvice na documentação e declaramos application/json como media type padrão de sucesso do springdoc; isso não troca a negociação/conversores MVC ou as regras de autorização.

A verificação observou que a versão atual omite type quando ele equivale ao padrão about:blank. Por isso type e instance são opcionais; title/status/detail refletem os erros exercitados. errors é um mapa opcional de mensagens de validação por campo. Exemplos são ilustrativos, não mensagens exatas exigidas dos handlers. Preservamos a mensagem genérica para falha inesperada e não adicionamos trace, SQL, senha ou nome de exception à resposta. Mensagens de erros MVC podem vir do framework e não são todas traduzidas para português.

Compra documenta o UUID da chave, equivalência do conteúdo, retenção, 201 também na recusa, body/Location original no replay e Idempotency-Replayed. Corrigimos a orientação de 409: conflito de conteúdo não deve ser reenviado cegamente como a mesma compra; timeout/resposta incerta exige preservar a chave e o conteúdo para reconciliar. Nenhum header Retry-After ou retry automático é prometido. Cache-Control no-store continua nos recibos/consultas financeiras e login conforme os controllers existentes.

Produto inexistente/desativado, conflitos de edição/desativação e leitura de estoque receberam descrições específicas. Conflito de escrita não fica documentado como regra de GET de saldo. DELETE é 204 sem corpo. O histórico administrativo diferencia pedido ausente de pagamento ausente somente no detalhe do pagamento; lista de estornos sem pagamento continua vazia. Cadastro mantém o Location identificador já existente e esclarece que leitura da própria conta é /users/me, não um GET público por ID. Não alteramos os recursos expostos por causa do Swagger.

Endpoints continuam com DTOs de sucesso próprios, listas paginadas e 400/401/403/404/409/406/415/500 conforme a operação. Recusa comercial de pagamento/estorno permanece no resultado 201/200 com estados explícitos, não em 500. Ausência de permissão continua sendo aplicada por Spring Security/services; anotações e o customizer apenas descrevem esse comportamento.

## Caso comercial, adversidades e garantias

Um integrador segue docs/API-V1.md para cadastrar, autenticar, preparar estoque como ADMIN, comprar, repetir, cancelar e consultar histórico. Exemplos exigem substituir os UUIDs por dados reais; não existem segredos padrão ou fixtures implícitas.

Os testes comparam o conjunto de métodos/caminhos do Spring com o OpenAPI, exigem segurança nas operações protegidas e validam status/media type/formato em erros reais. Também conferem headers de compra, recibo congelado versus GET atual e 204 sem corpo. Uma conta comum na rota administrativa recebe 403 e um pedido fora do seu escopo recebe 404, sem revelar proprietário. JSON inválido/campos não aceitos recebem 400 quando o endpoint consome corpo; query strings desconhecidas podem ser ignoradas sem ampliar autorização.

## Fronteiras dos módulos

Revisão dos imports de produção confirmou identity, inventory e payment dependendo somente de shared fora de seus próprios módulos; order depende de shared, inventory.api e payment.api. shared não importa domínios. Não há dependência circular ou import de entidades/repositories alheios. A revisão não transforma pacotes Java em barreira de segurança e não é análise formal de todas as formas de reflexão/SQL. A orquestração permanece no monólito modular.

## Vantagens, desvantagens e limites

Reutilizamos a stack, reduzimos repetição de descrições comuns e mantemos o esquema próximo aos endpoints. OpenAPI documenta erros e sucessos sem mudar respostas que os consumidores já recebem. O guia torna explícitas decisões comerciais que apenas um status HTTP não explica.

O customizer depende das anotações de segurança e da convenção de prefixo administrativo, que precisam acompanhar novas rotas; os testes ajudam a detectar divergência, sem substituir a revisão do Security. As verificações não constituem um validador completo de JSON Schema/OpenAPI nem certificação de todos os cenários comerciais. Não adicionamos essa dependência na V1 apenas para portfólio.

detail não é código estável de negócio. Um 409 ainda reúne causas diferentes; integrações que precisem decidir automaticamente sobre retries podem exigir códigos/tipos estáveis em evolução compatível. Paginação não é snapshot, histórico não é conciliação e rollback não cobre provedor remoto. Rota/operação desconhecida pode ser negada com 403 pela política padrão; não prometemos 404/405 universal. Segurança antes do MVC pode gerar 401 para um Bearer inválido mesmo numa rota pública.

## Quando reconsiderar

Novos consumidores, geração de SDK, códigos de erro estáveis, mudança incompatível de DTO/status/estado, auditoria regulatória ou contrato externo exigirão versionamento e validação adicionais. Considerar um validador de schemas quando houver necessidade demonstrada. Rever as regras de customização se surgirem grupos OpenAPI, novos mecanismos de autenticação, outros media types ou rotas fora das convenções. Recibos históricos precisam de estratégia própria antes de alterar incompatibilmente PurchaseResponse.

## Validação

ApiContractIntegrationTests passou com seis casos. A expectativa inicial de type obrigatório foi corrigida após observar o corpo real; não forçamos o runtime a preencher o campo omitido por padrão. A suíte focada de contratos/compra/histórico/estoque passou com 116 casos e clean verify conjunto passou com 277, sem falhas, erros ou ignorados. Compilação e execução confirmaram as APIs utilizadas com Java 25, Spring Boot 4.2.0 e springdoc 3.2.1 já existentes; não houve atualização de stack.

Os testes conferiram o conjunto exato de métodos/caminhos mapeados, requisitos de segurança, esquema/media type de erros, validação/JSON/binding 400, 401 com desafio Bearer, 403, 404, 409, 406, 415 e 500 genérico sem detalhes internos. Também verificaram headers/recibo 201, consulta atual após cancelamento e DELETE 204 sem corpo. Não afirmamos validação completa de todos os schemas ou mecanismos de segurança.

HTTP real no JAR confirmou OpenAPI com 24 operações, headers de compra e erros no formato documentado, incluindo type opcional. Exercitou descarte de corpo/reinício/replay, conflito de conteúdo, recusa 201, cancelamento, 400/401/403/406/409/415 e 204 vazio. A conferência SQL final confirmou registros/saldos e identidade do JSON persistido/recebido. 404 e 500 foram verificados por integração, sem endpoint artificial de falha em produção.

Guia docs/API-V1.md e README atualizados. Schemas temporários removidos, sete migrações de public válidas e PostgreSQL parado com volume preservado. Evidências locais: .maven-cache/stage14-contract-fixed.log, stage13-14-build.log, stage13-14-http.log e snapshot stage14-openapi.json. Logs diagnósticos anteriores registram a correção da expectativa do campo type. Cache/probe/snapshot não são artefatos versionados.

Referências: [customização e propriedades springdoc](https://springdoc.org/), [Problem Details no Spring MVC](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html) e [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html).
