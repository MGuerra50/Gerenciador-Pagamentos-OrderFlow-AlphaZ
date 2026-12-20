# ADR 0001 — Monólito modular e convenções iniciais

Data: 2026-12-15. Situação: aceita para a V1.

## Problema

Pedidos, estoque e pagamentos precisam colaborar preservando integridade. O projeto deve permitir aprender e explicar essas responsabilidades com infraestrutura proporcional à V1 e fronteiras claras para futuras mudanças.

## Alternativas

- Pacotes globais por camada: simples no início, mas misturam todos os domínios em um mesmo conjunto de services e repositories.
- Monólito modular por domínio: mantém uma aplicação e possibilita explicitar responsabilidades.
- Microsserviços: permitem implantação independente, mas introduzem rede, falhas parciais e consistência distribuída antes de existir um fluxo comercial.

Para respostas HTTP, consideramos envelopes próprios para toda resposta e o uso dos formatos nativos do HTTP/Spring com DTOs específicos.

## Decisão e justificativa

Usar uma aplicação Maven/Spring Boot com raiz `com.alphaz.orderflow`; manter a pasta existente `alphaZ`. Criar os pacotes abaixo somente quando houver implementação:

- `identity`: usuários, credenciais e permissões.
- `inventory`: catálogo, preços e disponibilidade.
- `order`: pedidos, itens e orquestração de compra/cancelamento.
- `payment`: regras financeiras, registros e contrato de processamento simulado.

Dentro de cada domínio, separar controller, service, repository, entity e DTO conforme a necessidade. Controller traduz HTTP; service coordena regras; repository persiste dados. Injeção por construtor deixará dependências obrigatórias explícitas.

Pedidos usa contratos públicos de estoque e pagamentos. Esses módulos não dependem de pedidos para executar suas regras. Não acessar repositories de outro módulo, introduzir ciclos ou transportar entidades JPA pelas fronteiras; preferir identificadores e DTOs. Planejar chaves estrangeiras e referências na etapa de persistência de cada domínio. `shared` só nasce para código transversal concreto.

Não adicionar framework de modularidade, projetos Maven separados ou interfaces para cada classe sem uma necessidade demonstrada. A aplicação principal fica acima dos módulos para permitir sua descoberta pelo Spring.

Convenções iniciais de API, a aplicar progressivamente:

- Recursos sob `/api/v1`, nomes no plural e em inglês; JSON com propriedades em camelCase.
- DTOs específicos e sucesso sem envelope genérico; `200` para leitura/resultado, `201` com `Location` quando houver criação de recurso e `204` quando a operação não tiver corpo.
- Erros em Problem Details (RFC 9457), usando o suporte do Spring; `400` para entrada inválida, `401` para autenticação ausente/inválida, `403` para acesso proibido, `404` para recurso inexistente e `409` para conflito de estado/unicidade. Casos de negócio específicos serão definidos junto ao endpoint.
- Não expor senha, stack trace, detalhes SQL ou exceções internas. Erros de validação terão informações úteis e seguras, implementadas junto ao cadastro. A configuração atual habilita Problem Details para as exceções MVC tratadas pelo framework; não substitui o tratamento futuro dos erros de negócio e segurança.
- Código e contratos em inglês; documentação e explicações de aprendizado em português. Paginação e erros de negócio serão definidos quando necessários.

Essa estrutura permite construir um domínio por vez e aplicar transações locais quando a persistência for introduzida.

## Vantagens e garantias esperadas

Uma unidade de execução, menor custo operacional e responsabilidades explícitas. O pacote raiz permite descoberta dos componentes futuros sem configurar varredura global. Convenções HTTP reduzem diferenças entre endpoints.

## Desvantagens e limitações

Implantação e escala continuam conjuntas. Pacotes não impõem isolamento automaticamente: fronteiras exigem disciplina e revisão. Atomicidade futura depende da configuração transacional e do banco compartilhado; não abrange um provedor financeiro externo.

## Quando reconsiderar

Requisitos de implantação independente, limites de carga medidos, equipes com autonomia operacional ou violações recorrentes das fronteiras podem justificar isolamento mais forte. Separação em serviços exigirá redesenhar transações, falhas e contratos.

## Validação

Nesta etapa, `clean verify` carregou o contexto na nova raiz e passou com um teste sem falhas. O JAR iniciou o Tomcat e respondeu a uma requisição HTTP real com 404 em `application/problem+json`, conforme a ausência de endpoint para `/`. Ainda não existem módulos comerciais para testar suas fronteiras. Nas etapas seguintes, revisar dependências e provar invariantes com testes relevantes.

Referências: [estrutura recomendada pelo Spring Boot](https://docs.spring.io/spring-boot/reference/using/structuring-your-code.html) e [Problem Details no Spring MVC](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html).
