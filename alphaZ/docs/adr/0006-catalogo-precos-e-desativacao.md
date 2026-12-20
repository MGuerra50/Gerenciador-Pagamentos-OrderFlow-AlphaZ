# ADR 0006 — Catálogo, preços e desativação

Data: 2026-12-16. Situação: aceita para a etapa 5.

## Problema e alternativas

Administradores precisam cadastrar/alterar produtos e retirar itens de venda, enquanto clientes consultam somente os ativos. Preços devem ser exatos e uma edição concorrente não deve sobrescrever silenciosamente uma desativação.

Consideramos `double`, centavos inteiros e `BigDecimal`; exclusão física ou flag de atividade; listagem irrestrita ou paginada; última gravação sem controle, bloqueio pessimista e versionamento otimista para edições sobrepostas.

## Decisão e justificativa

Criar catálogo em `inventory`, com entidade, repository, service e DTOs próprios, sem acessar repositories de identidade. Reutilizar o JWT e a política ADMIN no prefixo `/api/v1/admin/products`; consultas autenticadas ficam em `/api/v1/products`.

V3 cria `products`: UUID, nome, descrição opcional, preço, atividade, datas e versão. Nome não é identificador único; produtos de mesmo nome podem existir. A API não aceita ID, estado, moeda ou versão no corpo de criação/edição.

Preço usa `BigDecimal` e `NUMERIC(12,2)`, de 0,01 a 9.999.999.999,99. A moeda da V1 é BRL, informada na resposta e implícita nos registros. `@Digits` rejeita mais de duas casas; `setScale(2, UNNECESSARY)` normaliza sem arredondar valores que exigiriam perda de precisão. O banco verifica os limites. Centavos inteiros também seriam exatos, mas exigiriam conversões adicionais; o JDK/JPA já suportam decimal diretamente. Não adicionar biblioteca monetária para uma moeda e operações simples.

`PUT` substitui nome/descrição/preço, preservando identidade e atividade. Hibernate detecta alterações na entidade gerenciada e grava no commit. `@Version` faz a atualização depender da versão lida; conflito concorrente resulta em rollback e 409. Escolhemos otimista porque edições administrativas devem ser pouco disputadas, sem manter bloqueios pessimistas explícitos. Isso protege especialmente contra reativação acidental por uma gravação baseada em estado anterior.

`DELETE` desativa, sem apagar o registro. Repetição sequencial retorna 204 sem nova alteração. Cliente recebe 404 para produto desativado/inexistente; administrador mantém consulta ao registro. Alterar detalhes de produto inativo não o reativa. Não criar reativação ou exclusão física nesta etapa.

Listas usam páginas de base zero, tamanho padrão 20 e máximo 100, ordenadas por nome e ID. DTO próprio evita expor a serialização interna de `PageImpl`. Listagem administrativa inclui inativos. Erros de entrada são 400, sem login 401, falta de perfil 403, ausência 404 e conflito de versão 409.

## Casos adversos e garantias

- Preço negativo, ausente, fora da precisão ou com casas extras: rejeição, sem alteração persistida.
- Cliente tentando qualquer operação administrativa: recusa antes da operação de catálogo.
- Retirar produto de venda: ele deixa a consulta comum, mas o ID/registro permanecem disponíveis para referências futuras.
- Edição antiga em transação sobreposta à desativação: versão impede sobrescrita silenciosa; o cliente deve consultar o estado atual antes de decidir uma nova tentativa.

## Desvantagens e limitações

Versionamento interno não detecta uma tela antiga enviada depois de outra alteração já concluída: o contrato ainda não exige versão/ETag do cliente. A última requisição sequencial pode prevalecer. Operações simultâneas podem receber 409 e exigir decisão/reenvio; não fazemos retry automático de edição humana.

Paginação por offset não representa uma fotografia imutável; mudanças entre páginas podem alterar os resultados. Contagem e offsets grandes têm custo. Filtros, busca e ordenação configurável ficam para a evolução de consultas. Não há unicidade de nome, SKU, auditoria completa de alterações ou múltiplas moedas. Datas usam o relógio da aplicação.

Desativação preserva referências, mas não congela preços históricos por si só. Itens de pedido terão snapshot na etapa 7, e a compra revalidará atividade/preço/estoque dentro de sua transação. Estoque e compra ainda não estão implementados. Pagamentos reais, impostos, promoções e conversão monetária permanecem fora da V1.

## Quando reconsiderar

Adotar versão no contrato/ETag se houver editores com telas antigas ou maior disputa. Avaliar paginação por cursor, índices e consultas específicas quando houver volume medido. Novas moedas exigirão migração e política monetária explícita; rastreabilidade comercial exigirá auditoria de quem alterou preços/estado.

## Validação

Build e 77 testes aprovados: 43 anteriores e 34 casos do catálogo. Validaram JWT/perfis reais, extremos monetários, restrições do PostgreSQL, paginação, registro após desativação e conflito otimista controlado. Uma edição baseada em versão antiga foi rejeitada após desativação já confirmada, preservando nome/preço/atividade.

HTTP real confirmou 201/200 na administração, 403 para cliente tentando editar, 400 para preço/paginação inválidos, 204 em desativação/repetição e 404 para consulta comum de inativo. V3 aplicada em `public`; schemas de teste/probe removidos e banco parado com volume preservado. Nenhum produto ou administrador de validação foi deixado no desenvolvimento. Comandos e evidências estão no README.

Referências: [BigDecimal no Java 25](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/math/BigDecimal.html), [NUMERIC no PostgreSQL](https://www.postgresql.org/docs/18/datatype-numeric.html) e [validação Spring MVC](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html).

## Evolução na etapa 6

O [ADR 0007](0007-estoque-transacoes-e-bloqueios.md) adiciona bloqueio pessimista às escritas de produto existente para coordenar catálogo e estoque. `@Version` permanece como defesa adicional. A versão passa a ser exigida pelo ajuste absoluto de saldo, mas a edição de detalhes continua sem precondição de versão do cliente.
