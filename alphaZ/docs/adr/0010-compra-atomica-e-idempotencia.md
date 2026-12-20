# ADR 0010 — Compra atômica e idempotência

Data: 2026-12-18. Situação: aceita para a etapa 9.

## Problema e alternativas

Cliente pode reenviar uma compra porque não recebeu a resposta, enquanto dois compradores disputam estoque ou um administrador altera o catálogo. Precisamos concluir pedido, estoque, pagamento simulado e proteção do reenvio juntos, sem aceitar preço/titular fornecidos pelo cliente.

Consideramos transações separadas ou uma transação local; consulta antes de inserir, violação de unicidade com recuperação em outra transação, advisory lock ou INSERT ON CONFLICT; comparação de JSON bruto, hash ou conteúdo canônico; recarregar o pedido atual no replay ou guardar o recibo original. Não precisamos de Redis, fila, cache ou biblioteca adicional: Spring/JPA/JDBC/PostgreSQL da stack existente atendem a V1.

## Decisão e justificativa

`POST /api/v1/orders` exige JWT e header `Idempotency-Key` UUID. O corpo contém somente de 1 a 100 itens distintos com `productId` e `quantity` inteira positiva; DTOs e `UniqueProductsValidator` rejeitam dados ausentes, repetição e campos indevidos. O titular vem do JWT. Preço, nome, atividade e saldo vêm do contrato público de inventory sob seu bloqueio; pagamento usa o total calculado pelo pedido. Orders não acessa entidades/repositories de inventory/payment. A validação de entrada acontece no controller; PurchaseService é chamado com identidade e DTO já validados por essa entrada confiada.

`PurchaseService.purchase` abre a transação READ_COMMITTED, consulta/reserva a chave, reserva estoque, monta snapshots e cria pedido pendente. Chama PaymentService com o total do pedido; APPROVED confirma; DECLINED devolve unidades e cancela, preservando a recusa. Falha inesperada desfaz tudo, inclusive a chave. Serviços existentes MANDATORY participam da mesma transação; consultas de OrderService e JDBC usam a mesma conexão transacional configurada por JpaTransactionManager. Não há commit intermediário. Simulador continua local/imediato; esta atomicidade não envolve um provedor externo.

## Contrato de idempotência

O escopo é usuário + operação de compra + UUID. A operação está implícita na tabela exclusiva `purchase_requests`. Mesmo UUID de usuários diferentes é independente; chaves diferentes representam compras distintas, mesmo com itens iguais. Cliente deve gerar uma chave por intenção de compra e conservá-la nos reenvios.

`canonicalPayload` ordena IDs normalizados de UUID e registra produto/quantidade em texto versionado (`purchase:v1;id=quantidade;...`). A ordem da lista não tem significado comercial nesta V1; produtos repetidos são inválidos. Canonicalização evita conflito causado apenas pela ordem dos itens/formatos JSON. Guardamos o conteúdo completo, limitado a 5.000 caracteres, sem hash: até 100 itens cabem, comparação é exata e não adiciona risco de colisão ou algoritmo criptográfico sem necessidade. Preço não entra no conteúdo recebido; uma repetição retorna a compra original, sem cobrar preços novos do catálogo.

V7 cria a PK composta e FKs por UUID para usuário/pedido. Primeiro tentamos ler um resultado confirmado; se ausente, `claim` executa INSERT ... ON CONFLICT (customer_id, idempotency_key) DO NOTHING. A unicidade decide quem executa os efeitos. Se outra transação estiver em andamento, o INSERT espera: quando ela confirma, a segunda chamada não insere, consulta seu recibo e compara conteúdo; quando ela faz rollback, a segunda pode inserir e executar. READ_COMMITTED dá um novo snapshot à consulta seguinte. Não capturamos uma violação de unicidade para continuar numa transação abortada, nem dependemos apenas do SELECT inicial.

Espera pelo lock da chave é limitada a cinco segundos por aquisição. Timeout resulta em 409, informando que pode haver processamento e orientando reenviar mesma chave/conteúdo depois. Falha/espera de estoque também pode resultar em 409 e rollback da chave. Não há 202, consulta pública de chave ou retry automático. Um registro incompleto já confirmado por SQL indevido retorna 409, sem executar efeitos; não há recuperação automática desse uso fora do service.

Depois da decisão, serializamos `PurchaseResponse` com pedido e recibo financeiro e guardamos o texto JSON junto com o ID. O retorno HTTP só ocorre depois do commit da transação. Primeira resposta e replay usam 201 e o mesmo body/Location; `Idempotency-Replayed` indica false/true e Cache-Control é no-store. Recusa também retorna 201 porque criou pedido cancelado, com pagamento DECLINED explícito. Falhas de validação/estoque não recebem recibo persistido.

Guardar texto preserva exatamente o recibo, sem recalcular datas/nomes/preços ou depender de posterior mudança no pedido. Replay não é consulta do estado atual: após cancelamento futuro, pode reapresentar a confirmação original; GET /orders/{id} mostra a situação atual. Mudança no formato dos DTOs também não reescreve recibos antigos. Garantir evolução/versionamento desses recibos será necessário antes de alterar incompatibilmente o contrato.

## Retenção e falhas

Na V1 não há expiração nem limpeza automática: chave e recibo ficam retidos junto ao histórico. A garantia vale enquanto o registro é preservado. Se removido manualmente, reenvio pode gerar outra compra. Requeremos política comercial explícita antes de introduzir TTL/limpeza. FKs impedem excluir pedido/usuário referenciados sem tratar esse histórico.

Antes do commit, rollback remove a chave e permite nova execução, inclusive após corrigir saldo ou enviar outro conteúdo para a chave que nunca foi confirmada. Depois do commit, perda de resposta é resolvida pelo replay do recibo. Após timeout, usar outra chave pode representar uma segunda compra: o cliente deve manter a original. Uma exceção posterior ao resultado do simulador ainda desfaz os registros locais; cobrança remota real poderia já ter ocorrido e não seria desfeita. Identificadores gerados numa transação abortada podem mudar na nova tentativa.

## Garantias, custos e limitações

- Estoque e preço são revalidados sob o protocolo da etapa 6; lotes têm ordem fixa de bloqueio. Perdedores na última unidade não deixam pedido/pagamento/chave parcial. Alterações administrativas seguem o mesmo protocolo.
- Mesma chave/conteúdo não repete efeito financeiro após confirmação; conteúdo diferente retorna 409. A chamada em espera não acessa dados não confirmados e não executa efeitos antes de ganhar a chave.
- Recusa preserva evidência comercial e repõe o disponível na mesma transação. Exceção inesperada após reserva/pagamento/serialização desfaz todo o conjunto local.
- Validação rejeita preço/total/titular arbitrários. A API financeira avulsa permanece inacessível; autorização de compra usa a identidade validada pelo Security.

Transações seguram locks de estoque até completar o simulador e gravar o recibo. A espera limita cada aquisição, não a duração global de um lote/consulta/operação; não há garantia de justiça, limite global de threads ou reconciliação. SQL/JDBC específico é uma dependência do PostgreSQL, escolhida para deixar explícita a coordenação da chave. O JSON duplicado e a retenção sem expiração custam espaço; texto não tem validação estrutural adicional no banco, e SQL privilegiado pode burlar regras de domínio. IDs/chaves na tabela não contêm senha ou JWT, mas o recibo faz parte dos dados privados de compra.

Escritas de outros módulos continuam atrás de seus contratos; não tornamos a organização de pacotes uma barreira de segurança contra código Java confiado. Cancelamento/estorno comercial ainda é etapa 10. Idempotência não reconhece intenção humana entre chaves distintas nem oferece cobrança externa exatamente uma vez.

## Quando reconsiderar

As revisões posteriores estão nos [ADRs 0013](0013-revisao-do-protocolo-de-concorrencia.md) e [0014](0014-consolidacao-da-idempotencia.md): aprofundam contenção, falhas e alternativas mantendo o protocolo. Medir espaço/latência antes de adotar TTL, compressão, hashes ou outro armazenamento. Reavaliar suporte a chaves opacas, tempo de espera, resposta em andamento e versionamento conforme clientes reais. Provedor externo exigirá estados de resultado desconhecido, chave estável no provedor, reconciliação/webhooks e outra coordenação; não colocar uma chamada remota lenta neste trecho com locks. V2 deve partir dessas limitações, sem presumir que trocar o simulador seja suficiente.

## Validação

`clean verify` aprovado com 197 testes, sem falhas/erros/ignorados: 162 anteriores, 34 casos de compra e um fluxo completo adicional com simulador real configurado para recusar. JDK 25.0.2/Spring Boot 4.2.0 e dependências existentes mantidos; V7 aplicada e Hibernate validou o schema.

Testes verificaram aprovação/recusa, total com preços do banco, saldo, titularidade, DTO/header, duplicidade de produto, limites de 100 itens/quantidade máxima, recibo exato após catálogo mudar, chave por usuário, chaves distintas, conflito de conteúdo, rollback em diferentes pontos e chave liberada após falha. Disputas confirmadas por pg_blocking_pids cobriram mesma chave, conteúdo divergente, última unidade entre usuários, aquisição depois do rollback do primeiro, timeout e preço/nome alterados pelo administrador durante a espera.

O primeiro teste de timeout mostrou que JdbcTemplate entregou SQLSTATE 55P03 como UncategorizedSQLException. PurchaseRequestRepository passou a traduzir especificamente indisponibilidade/deadlock de lock, preservando outros erros. O teste HTTP comprovou 409 após espera e replay bem-sucedido depois, em vez de 500. Uma asserção monetária foi ajustada para comparar valor numérico, sem exigir que o parser JSON preserve escala decimal.

JAR via HTTP real: compra aprovada 201/CONFIRMED, repetição 201 com body idêntico, conteúdo diferente 409, duas chamadas simultâneas na mesma chave com um resultado, recusa 201/CANCELED/DECLINED e estoque reposto. Foram confirmados dois pedidos aprovados, um recusado e três recibos, sem duplicação. Header ausente 400 e anônimo 401. OpenAPI documentou o endpoint. Schema do probe e todos os schemas de teste removidos; nenhum recibo de validação deixado em public, PostgreSQL parado com volume preservado. Evidências locais no README.

Referências: [INSERT ON CONFLICT](https://www.postgresql.org/docs/18/sql-insert.html), [READ COMMITTED](https://www.postgresql.org/docs/18/transaction-iso.html) e [validação Spring MVC](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html).
