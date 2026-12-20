# ADR 0008 — Pedidos, histórico e titularidade

Data: 2026-12-18. Situação: aceita para a etapa 7.

## Problema e alternativas

O cliente precisa consultar o que comprou mesmo depois de o catálogo mudar. Um preço atual não pode substituir o preço da compra, e conhecer o UUID de um pedido não pode permitir acesso aos dados de outra conta.

Consideramos consultar nome/preço atuais por relacionamento JPA com Product ou copiar os dados para o item; relacionamentos JPA entre todos os módulos ou IDs com chaves estrangeiras; carregar todos os itens em cada página ou separar resumo de detalhe; CRUD de pedidos ou escrita interna sob orquestração. Para estados, consideramos setters livres ou transições explícitas. Para totais, consideramos apenas cálculo em toda leitura ou total persistido com cálculo na criação.

## Decisão e justificativa

V5 cria `orders` e `order_items`. `PurchaseOrder` controla seus itens por `OneToMany`; `OrderItem` referencia seu pedido por `ManyToOne` LAZY. O cascade é somente PERSIST, e não há remoção automática de itens ou setters para modificar seus dados. A coleção retornada é uma cópia não modificável. Esse relacionamento é interno ao módulo `order`; os vínculos com usuário/produto são UUIDs, com FKs sem exclusão em cascata, sem importar entidades/repositories de outros módulos. Os serviços de pedidos não consultam repositories de identidade ou estoque.

Cada `OrderLine` interno contém ID, nome, preço e quantidade. O item guarda esses dados históricos; nomes e preços não são buscados novamente no catálogo para mostrar o pedido. O construtor valida de 1 a 100 produtos distintos, preço entre 0,01 e 9.999.999.999,99 e quantidade inteira positiva. O subtotal é calculado, sem coluna redundante; o total é calculado na criação e persistido imutável pelo mapeamento JPA. `NUMERIC(24,2)` comporta até 100 itens com preço/quantidade máximos do catálogo/estoque, sem limitar o total ao preço máximo de um produto. A moeda continua BRL implícita no banco e explícita no DTO.

Os dados de `OrderLine` são fatos confiados ao chamador interno. Esta etapa não prova que o preço foi obtido sob bloqueio nem que houve reserva: na etapa 9 a orquestração de pedidos receberá `ReservedProduct` pelo contrato público de inventory e converterá seus valores. Não aceitar snapshots ou totais arbitrários de um cliente HTTP. Não criamos endpoint de escrita incompleta.

O ciclo permite PENDING → CONFIRMED, PENDING → CANCELED e CONFIRMED → CANCELED. `confirm` e `cancel` verificam a transição e atualizam datas; cancelamento após confirmação preserva `confirmedAt`. CANCELED é terminal, e repetição da transição é conflito. A orquestração futura decidirá como responder de forma idempotente a repetições e quando chamar cada método; método de estado sozinho não cobra, estorna, devolve estoque ou comprova autorização financeira. `OrderLifecycleService.createPending/confirm/cancel` exigem transação externa (`MANDATORY`), sem HTTP, para futura composição atômica. `@Version` rejeita transições concorrentes baseadas em entidade antiga; locks da compra/cancelamento serão integrados nas etapas 9/10.

`GET /api/v1/orders` usa somente o subject do JWT como titular. `GET /api/v1/orders/{id}` filtra simultaneamente ID e titular no repository. Pedido alheio e inexistente recebem o mesmo 404, sem resposta contendo dados do dono. ADMIN usa essas rotas como qualquer conta, vendo apenas seus próprios pedidos; para suporte tem `GET /api/v1/admin/orders` e `/{id}`, autorizados pelo perfil atual já consultado pelo Security.

Listagens retornam resumos sem itens; detalhes carregam os itens com EntityGraph e montam DTO dentro da transação de leitura. Evitamos serializar entidades, recursão de relacionamentos e carregamento de coleção junto à paginação. Páginas começam em zero, padrão 20 e máximo 100, ordenadas por createdAt DESC e ID DESC. Dois índices atendem os caminhos de consulta por titular e administração. Filtragem avançada fica para a etapa 11.

Não adicionamos bibliotecas ou alteramos versões. Reutilizamos Spring Data JPA, Hibernate, Spring Security e PostgreSQL da stack atual; build, migração e execução HTTP validaram sua aplicação nesta etapa.

## Casos adversos e garantias

- Catálogo muda de nome/preço ou produto é desativado: detalhe continua exibindo snapshot e total originais.
- Cliente tenta trocar titular por query string ou abrir UUID alheio: consulta permanece restrita ao JWT; tentativa não revela o pedido.
- Falha depois do flush da criação: rollback remove pedido e itens persistidos naquela transação.
- Confirmação antiga disputa com cancelamento já confirmado: `@Version` rejeita a gravação antiga; CANCELED permanece terminal.
- Referência a usuário/produto inexistente, quantidade não positiva, preço/total inválidos ou estado incompatível com datas: validações/restrições recusam. FKs impedem apagar fisicamente usuário/produto já referenciado.
- Item histórico não é atualizado pelos caminhos de domínio/JPA oferecidos; não há endpoint para editar ou excluir pedido/itens.

## Vantagens, desvantagens e limitações

Snapshot torna a consulta histórica independente do catálogo, ao custo de duplicar nome/preço. Total persistido facilita páginas sem ler todos os itens, ao custo de redundância: a aplicação garante a soma; não há trigger que confira total versus linhas ou obrigue ao menos um item em SQL direto. Checks são locais às linhas, não uma garantia de consistência de todo o agregado contra SQL administrativo. Campos `updatable=false` e ausência de setters também não tornam o banco imutável contra acesso SQL privilegiado.

IDs desacoplam entidades Java, mas as FKs acoplam o schema no mesmo banco; extração para microsserviços exigirá substituir essa integridade local por outro mecanismo. Apagar uma conta com pedidos exige política de retenção/anonimização ainda não implementada. Não há snapshot completo de dados pessoais, impostos, descontos, frete, entrega, devoluções parciais ou moeda por pedido. Datas usam relógio da aplicação. Lista paginada por offset não é uma fotografia entre requisições e tem custo de contagem/deslocamento.

Serviços internos de ciclo de vida confiam no chamador; não verificam dono, pagamento ou estoque. A barreira atual é ausência de endpoint de escrita e a organização do código. Esta etapa comprova modelagem/leitura e rollback local, não compra, cobrança, estorno ou cancelamento comercial completos. Pedidos preparados nos testes/probe são fixtures, não compras reais. Os estados não contemplam pagamento externo pendente/desconhecido.

## Quando reconsiderar

Adicionar estados e coordenação quando houver pagamentos remotos/assíncronos; revisar a fronteira ao separar bancos na V2. Adotar auditoria de transições, retenção e anonimização conforme necessidade comercial. Rever índices/paginação com volume medido e filtros da etapa 11. Se houver exigência de escrita por outras aplicações, reforçar integridade do agregado e governança do banco; se itens precisarem mudar, modelar correção/cancelamento com histórico explícito.

## Validação

`clean verify` aprovado com 133 testes, sem falhas/erros/ignorados: 111 anteriores e 22 de pedidos. Os novos casos cobrem snapshots, exatidão e limites monetários (100 itens e quantidade máxima), titularidade/JWT/perfis, paginação, transições/datas, conflito otimista, rollback após flush, ausência de endpoints de escrita, FKs/CHECKs e OpenAPI.

HTTP real do JAR: consulta própria 200, pedido alheio 404, rota administrativa por cliente 403, página inválida 400 e criação de pedido via HTTP negada. ADMIN consultou os dois titulares; o cliente viu apenas seu pedido mesmo enviando customerId alheio. Após mudar nome/preço e desativar o produto, o detalhe manteve nome e preço originais (10,00 frente a 25,00 no catálogo). As fixtures foram inseridas somente no schema temporário do probe, sem representar compras. V5 aplicada em public; todos os schemas temporários removidos, nenhum pedido deixado no desenvolvimento e banco parado com volume preservado. Logs e comandos no README.

Referências: [EntityGraph e métodos de consulta no Spring Data JPA](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html), [constraints no PostgreSQL](https://www.postgresql.org/docs/18/ddl-constraints.html) e [rollback no Spring](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/rolling-back.html).
