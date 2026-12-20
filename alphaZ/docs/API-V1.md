# Guia de consumo da API V1

Backend local: http://localhost:8080. Swagger UI: /swagger-ui/index.html. Especificação gerada: /v3/api-docs. Ajuste a porta conforme a inicialização. Não há cliente web nem provedor financeiro real.

API e banco podem ser executados juntos pelo Compose conforme CONTAINERS.md. Saúde fica fora das 24 operações comerciais do OpenAPI: GET /actuator/health/readiness inclui o banco e responde 503 quando indisponível; GET /actuator/health/liveness indica vida da aplicação sem depender do banco. As respostas públicas mostram somente status. Não há acesso amplo a endpoints de gestão.

## Primeiro acesso

1. POST /api/v1/users, Content-Type application/json:

```json
{"name":"Cliente","email":"cliente@example.com","password":"SenhaDeExemplo123!"}
```

Retorna 201 e UserResponse, sem senha/hash. O cadastro público cria CUSTOMER. Location identifica o usuário criado; não existe GET público por esse ID. Após login, consulte GET /api/v1/users/me. ADMIN é provisionado explicitamente pelo procedimento do README.

2. POST /api/v1/auth/login com email/password. Retorna 200, accessToken, tokenType Bearer e expiresIn em segundos. No Swagger, clique Authorize e informe somente accessToken. Em cliente HTTP, envie Authorization: Bearer <accessToken>. Token/senha não são exemplos de dados a publicar ou persistir no repositório.

3. Para preparar venda, autentique como ADMIN. POST /api/v1/admin/products com {"name":"Mouse","price":99.90}; retorna 201 e Location administrativo. POST /api/v1/admin/products/{id}/stock/additions com {"quantity":5}; retorna 200. Cadastro começa com saldo zero. Adição de estoque não é idempotente: repetir soma novamente.

4. Como cliente, GET /api/v1/products. Use o ID real do produto retornado nos próximos passos; UUIDs exibidos como exemplo no Swagger não são fixtures existentes.

## Comprar e reenviar com segurança

POST /api/v1/orders, Content-Type application/json, Authorization Bearer e Idempotency-Key com um UUID gerado para esta intenção de compra:

```json
{"items":[{"productId":"fc7f265d-0c07-4fc5-8e5c-1ee794a90a03","quantity":2}]}
```

Substitua o UUID pelo produto criado. Não envie preço, total ou titular. Existem de 1 a 100 produtos distintos, quantidades inteiras positivas e valores somente em BRL. Preços e disponibilidade são revalidados no banco.

201 significa que a solicitação foi processada e o pedido criado, inclusive quando payment.status é DECLINED e order.status é CANCELED. Confira os estados, não apenas o código HTTP. Sucesso aprovado traz CONFIRMED/APPROVED. Header Location permite consultar GET do pedido; Cache-Control é no-store.

Reenvie chave e itens originais depois de resposta incerta. Ordem dos itens/propriedades JSON, espaços e representação maiúscula do UUID não mudam o conteúdo. Replay retorna 201, mesmo body/Location e Idempotency-Replayed: true. A primeira execução informa false. Uma nova chave pode gerar outra compra; não a gere automaticamente após timeout.

Mesma chave com outro produto/quantidade recebe 409, sem substituir o recibo anterior. Outro usuário pode usar o mesmo UUID de chave independentemente. Um conteúdo inválido é rejeitado pela validação, inclusive se a chave já existe; replay não dispensa autenticação e validação de entrada.

Sem commit, não existe recibo confirmado: rollback libera a chave. Depois de commit, o recibo persiste mesmo se a resposta for descartada ou o processo reiniciar usando o mesmo banco. Não há TTL/limpeza automática; remover o registro remove a proteção. Um registro incompleto criado fora do fluxo resulta em conflito e exige investigação, sem reexecução automática.

## Cancelamento e histórico

POST /api/v1/orders/{id}/cancel não exige Idempotency-Key nem corpo útil. Retorna 200 para solicitação processada: estorno APPROVED cancela e devolve estoque; DECLINED mantém CONFIRMED e registra tentativa. Nova solicitação elegível pode tentar novamente depois de recusa. Pedido já cancelado retorna a situação atual sem novo efeito. Somente cancelamento integral.

GET /api/v1/orders/{id} mostra o estado atual; GET /payment mostra a cobrança original; GET /refunds lista tentativas de estorno. Um pagamento originalmente APPROVED continua assim após estorno; consulte os estornos para saber do reembolso. Replay da compra mantém o recibo original, mesmo que o GET agora mostre CANCELED. Pedido próprio sem pagamento retorna 404 no pagamento e página vazia nos estornos.

Cliente consulta apenas os próprios pedidos. Pedido alheio/inexistente recebe 404. ADMIN acessa terceiros pelas rotas /api/v1/admin/orders; usar a rota comum como ADMIN continua limitado aos próprios pedidos. Não existe endpoint financeiro avulso para cobrar/estornar sem o fluxo de pedido.

## Filtros e páginas

Páginas começam em 0, padrão size=20, máximo 100. A resposta contém items, page, size, totalElements e totalPages. sort é um enum; não aceita nomes livres de colunas. ID desempata na mesma direção. Os filtros são aplicados no banco antes da paginação.

- Produtos: name contém texto literal, minPrice/maxPrice inclusivos. sort NAME/PRICE/CREATED_AT, direction ASC/DESC; padrão NAME/ASC. Catálogo comum somente ativos. ADMIN pode filtrar active.
- Pedidos: status PENDING/CONFIRMED/CANCELED, createdFrom/createdTo; sort CREATED_AT/TOTAL, padrão CREATED_AT/DESC. Apenas ADMIN pode selecionar customerId.
- Estornos: status PENDING/APPROVED/DECLINED, createdFrom/createdTo; sort CREATED_AT/STATUS, padrão CREATED_AT/DESC.

Datas são instantes com fuso/UTC: createdFrom=2026-01-01T00:00:00Z&createdTo=2026-02-01T00:00:00Z inclui o início e exclui o fim, filtrando createdAt. Início deve ser anterior ao fim. Offset com + deve ser codificado como %2B na URL. Páginas não congelam o banco entre requisições. Parâmetros de query não reconhecidos podem ser ignorados, sem ampliar permissões. Campos JSON não reconhecidos são rejeitados quando o endpoint declara um corpo; endpoints sem corpo declarado não interpretam esse conteúdo como comando.

## Erros e limites do contrato

Erros usam application/problem+json, com title/status/detail. type é opcional: quando ausente, significa about:blank; instance também pode estar ausente. errors aparece em validações por campo. Não use detail como código estável para decisões automáticas. A especificação descreve os campos opcionais e inclui exemplos ilustrativos.

- 400: entrada, JSON, enum, intervalo, página ou UUID inválidos. Corrija os dados.
- 401: credenciais/token ausentes, inválidos ou conta indisponível. Desafio WWW-Authenticate: Bearer. Cabeçalho Bearer inválido pode ser recusado pelo filtro mesmo em uma rota pública.
- 403: usuário autenticado sem permissão ou rota/operação bloqueada pela política. A API usa negação por padrão; caminho desconhecido não tem promessa universal de 404.
- 404: recurso ausente ou fora do escopo permitido na operação documentada.
- 409: conflito de negócio, versão ou contenção. Conteúdo incompatível não se resolve repetindo o mesmo pedido incompatível. Resultado incerto requer preservar chave/itens e reconciliar; consultar o pedido quando seu ID for conhecido.
- 406/415: Accept indisponível ou Content-Type incompatível. Use JSON para os corpos documentados.
- 500: falha inesperada, com mensagem genérica. Não implica que todo efeito externo foi desfeito; após resposta incerta, não troque cegamente a chave.

DELETE de produto retorna 204 sem corpo e desativa, preservando histórico. Não interprete ausência de corpo como falha. Os modelos de sucesso seguem DTOs específicos, sem envelope universal. Mudanças incompatíveis de campos/estados/status exigem revisar consumidores e recibos históricos. Swagger não executa permissões nem substitui testes: anotações documentam e Spring Security/services aplicam as regras.

## Simplificações comerciais

Simulador local, estorno integral, banco único, retenção sem política de limpeza, ausência de conciliação externa e paginação por offset são escolhas da V1. Locks/rollback locais não garantem cobrança externa exatamente uma vez nem auditoria financeira inviolável. Operações administrativas de adição não têm chave idempotente. Estas limitações orientam a V2; consultar os ADRs 0014/0015 e o README para evidências e decisões.
