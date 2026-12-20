# ADR 0012 — Consultas, filtros e histórico financeiro

Data: 2026-12-18. Situação: aceita para a etapa 11.

## Problema e alternativas

Cliente precisa acompanhar uma compra e suas tentativas de estorno; suporte precisa investigar recusas com filtros. Paginar depois de filtrar em Java produziria totais/páginas incorretos e carregaria dados demais. Filtros não podem ampliar titularidade, escolher colunas arbitrárias ou revelar referências internas do processador. Consultas de listas não devem gerar uma busca adicional por item (N+1).

Consideramos um método de repository por combinação, JPQL com todos os parâmetros opcionais, Criteria/Specification e biblioteca adicional de consultas. Para histórico, consideramos um extrato global com joins entre módulos ou consultas por pedido autorizado. Para leitura financeira, consideramos entidades completas ou projeções fechadas. Optamos por recursos já disponíveis no Spring Data JPA, sem alterar versões ou dependências.

## Decisão e justificativa

Catálogo filtra nome literal sem distinguir maiúsculas/minúsculas conforme lower/collation do banco, minPrice/maxPrice inclusivos e active opcional apenas na administração. Os caracteres %, _ e barra invertida são escapados para não virar curingas do LIKE. A consulta comum sempre exige active=true; query string não muda essa regra. Não há busca por relevância, remoção de acentos ou mecanismo textual novo.

Pedidos filtram status e período de criação. ADMIN pode informar customerId; na rota comum, o titular é sempre o subject do JWT. O predicate do titular entra na mesma consulta AND dos demais filtros. Períodos usam createdFrom inclusivo e createdTo exclusivo, exigindo início anterior ao fim quando ambos existem. Datas são instantes ISO com UTC/fuso, não datas locais sem horário. O intervalo se refere a createdAt, não a processedAt ou à última alteração.

ProductSpecifications, OrderSpecifications e RefundSpecifications montam somente predicates informados, aplicados no banco antes de ordenar/paginar/contar. Essa composição evita uma família de métodos para todas as combinações e parâmetros nulos ambíguos em SQL. Usamos Specification/JpaSpecificationExecutor já suportados pela stack, sem QueryDSL, metamodelo gerado ou DSL própria.

Todas as páginas continuam base zero, padrão 20 e máximo 100. Sort é um enum que mapeia apenas propriedades conhecidas: catálogo NAME/PRICE/CREATED_AT, pedidos CREATED_AT/TOTAL e estornos CREATED_AT/STATUS. Direction aceita ASC/DESC. ID é desempate na mesma direção; datas iguais não deixam a ordem indefinida. Padrões anteriores de catálogo (nome ascendente) e pedidos (criação descendente) são preservados; estornos começam pelos mais recentes. Faixa de preço/período inválidos, enum inválido ou paginação inválida retornam 400.

## Histórico e fronteiras

Novas rotas GET /api/v1/orders/{id}/payment e /refunds permitem consultar a cobrança original e tentativas de estorno; /api/v1/admin/orders/{id}/payment e /refunds são exclusivas de ADMIN. A comum permanece restrita ao titular, inclusive para ADMIN. A resposta financeira usa Cache-Control no-store. Sem autenticação é 401, cliente na rota administrativa 403 e pedido alheio/inexistente 404. Pedido próprio sem pagamento retorna 404 no detalhe do pagamento e página vazia de estornos. Estornos podem ser filtrados por status/período, sem aceitar outro paymentId vindo do cliente.

OrderFinancialService primeiro consulta existência/titularidade no seu próprio repository. Depois chama PaymentQueryService pelo contrato público de payment.api. Financeiro continua independente das entidades/repositories de pedidos e identidade; pedidos não consulta repositories financeiros. Não há joins Java/JPA entre módulos nem extrato global paginado reunindo todas as contas. Para acompanhar vários pedidos, o cliente lista seus pedidos com filtros e abre o financeiro de cada um. Um extrato global seria um requisito separado, com estratégia explícita de leitura e autorização.

PaymentQueryService exige a transação de leitura do chamador. PaymentHistoryView e RefundHistoryView são projeções fechadas internas aos repositories: selecionam IDs, valor, estado/código e datas, deixando de fora versão e referência técnica. Os proxies de projeção são mapeados para PaymentReceipt/RefundReceipt; entidades/proxies não são serializados na API. RefundPageResponse mantém o contrato de paginação próprio. A consulta projetada de estornos usa findBy(spec, q -> q.as(...).page(...)).

APPROVED no pagamento continua representando a cobrança original, mesmo após estorno; o histórico de estornos mostra o reembolso e suas recusas anteriores. Recibos de idempotência da compra permanecem congelados; estas consultas leem a situação persistida atual. Consultar histórico não cobra, estorna ou altera estoque. Listas de pedidos continuam sem carregar itens; detalhe de pedido mantém EntityGraph da etapa 7.

## Vantagens e desvantagens

Filtros são combináveis, totais/páginas refletem a mesma seleção e ordenação não aceita nomes arbitrários. Projeções reduzem colunas e hidratação desnecessária; quantidade de consultas financeiras não cresce por item da página. Separar financeiro por pedido torna titularidade explícita e preserva a direção das dependências.

O custo é mais tipos para filtros/ordenação/projeções e cuidado ao refatorar nomes de propriedades usados nos predicates. A consulta financeira faz checagem do pedido e localização do pagamento antes da página; esse custo constante é deliberado. Ler páginas de muitos pedidos individualmente pode exigir mais chamadas HTTP; não apresentamos esse fluxo como um extrato agregado otimizado.

## Garantias e limitações comerciais

Restrições de titularidade são aplicadas na seleção, e filtros não as substituem. Apenas campos previstos saem na resposta. A estrutura não é auditoria financeira inviolável, não verifica saldo bancário nem reconcilia provedor externo. Estados PENDING podem existir em fixtures/uso interno, mas as orquestrações normais concluem ou fazem rollback, como nas etapas anteriores.

Paginação por offset não garante uma fotografia imutável entre chamadas. Inserções, cancelamentos ou novos estornos podem mudar contagem/posição entre páginas. Contagem e offsets altos têm custo; tamanho máximo da página limita a resposta, não o trabalho total do banco. Busca contains com lower/LIKE e ordenações diferentes dos índices existentes podem fazer scans/sorts. Não adicionamos índices sem medir volume/plano; reutilizamos os índices de pedido por titular/criação e estorno por pagamento/criação, entre outros já existentes.

Não há migração nova: filtros usam colunas existentes. Não há cache, Redis, busca externa, exportação ou agregação global. Query strings não reconhecidas seguem o comportamento já existente do MVC: podem ser ignoradas, mas não selecionam outro titular/pagamento nem são usadas como SQL. Registros com acesso autorizado continuam privados e sujeitos à política de retenção ainda simplificada da V1.

## Quando reconsiderar

Medir planos, cardinalidade e latência com dados comerciais antes de criar índices adicionais, busca especializada ou paginação por cursor. Um extrato global exigiria um contrato de consulta, autorização e leitura próprios, evitando dependências circulares. Consistência entre várias páginas/recursos, retenção, exportação e auditoria regulatória exigirão requisitos explícitos. V2 pode precisar projeções de leitura alimentadas por eventos e reconciliação; as projeções JPA atuais não resolvem coordenação distribuída.

## Validação

Build clean verify aprovado com 255 testes, sem falhas, erros ou ignorados: 219 anteriores e 36 casos novos. Filtros combinados, caracteres literais no nome, preço/período inválidos, fusos equivalentes, paginação/ordenação com desempate, isolamento por titular e consultas administrativas foram verificados com PostgreSQL real. Histórico preservou cobrança original e tentativas recusadas/aprovadas, sem expor referência técnica ou processar nova operação financeira.

Estatísticas do Hibernate confirmaram quantidade igual de consultas para páginas de 2 e 20 estornos, sem carregar entidades Payment, Refund ou PurchaseOrder no histórico e sem fetch adicional de coleções. A listagem de pedidos também não buscou coleções de itens. Isso comprova os cenários testados, não um limite universal de custo/latência.

JAR por HTTP real confirmou filtros do catálogo/pedidos, período e status de estornos, pagamento 200, histórico 200, filtro inválido 400, pedido alheio 404, cliente na rota administrativa 403 e ADMIN autorizado 200. Fluxo incluiu recusa seguida de aprovação de estorno e cancelamentos simultâneos. Três pedidos cancelados, três estornos aprovados e uma recusa foram conferidos no schema temporário antes de removê-lo. Sete migrações existentes continuaram válidas e nenhum schema temporário permaneceu.

Evidências locais: .maven-cache/stage11-history.log, .maven-cache/stage11-build.log e logs stage11-public/refused/approved-startup.log. Verificação HTTP reproduzível em .maven-cache/verify-stage11.ps1; usa contas/produtos temporários e compras pela API. Cache/probe não são artefatos versionados. Não houve alteração de versões, bibliotecas ou schema nesta etapa.

Referências: [Specifications e consultas projetadas](https://docs.spring.io/spring-data/jpa/reference/jpa/specifications.html) e [projeções fechadas](https://docs.spring.io/spring-data/jpa/reference/repositories/projections.html).
