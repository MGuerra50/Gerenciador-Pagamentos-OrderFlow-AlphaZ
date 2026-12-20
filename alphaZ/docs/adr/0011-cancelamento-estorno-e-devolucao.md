# ADR 0011 — Cancelamento, estorno e devolução de estoque

Data: 2026-12-18. Situação: aceita para a etapa 10.

## Problema e alternativas

Titular e suporte podem solicitar cancelamento ao mesmo tempo ou reenviar após perder a resposta. Um estorno e a devolução do estoque não podem acontecer duas vezes. Recusa de estorno é um resultado comercial que precisa permanecer no histórico, sem cancelar indevidamente o pedido.

Consideramos verificar estado sem lock, confiar apenas no @Version ou no índice único de estorno, e bloquear o pedido antes de decidir. O índice financeiro sozinho não coordena a devolução de unidades nem o estado do pedido. Consideramos também exigir chave nova de idempotência, guardar resposta de cancelamento ou usar estado terminal para proteger o efeito. Para recusa, as alternativas eram rollback ou registro de tentativa com manutenção da confirmação.

## Decisão e justificativa

CancellationService abre uma transação READ_COMMITTED para autorização por seleção, lock, estorno, devolução e mudança de estado. As rotas são POST /api/v1/orders/{id}/cancel e POST /api/v1/admin/orders/{id}/cancel, sem corpo de entrada. A comum usa subject do JWT e filtra pedido/titular na própria query bloqueante; a administrativa exige ADMIN pelo Security e pode selecionar qualquer pedido. ADMIN na rota comum continua restrito aos próprios pedidos. Pedido alheio e inexistente retornam o mesmo 404, sem dados do titular.

OrderRepository usa PESSIMISTIC_WRITE somente na linha do pedido, sem fetch join da coleção no SELECT bloqueante. Os itens históricos, imutáveis pelos caminhos oferecidos, são carregados dentro da transação quando necessários. A revalidação do estado ocorre após obter o lock; o segundo cancelamento aguarda a primeira transação e considera seu resultado confirmado.

Se CANCELED, retornar OrderResponse atual e o estorno aprovado existente, quando houver, sem nova chamada ao processador ou devolução. Pedido cancelado pela recusa da compra pode não ter estorno e retorna refund null. Se PENDING, conflito 409. Se CONFIRMED, chamar o contrato público financeiro refundForOrder: ele localiza o pagamento dentro do próprio módulo e reutiliza a regra de estorno integral. Ausência de pagamento ou pagamento inelegível gera 409.

APPROVED devolve unidades com InventoryService.release e cancela o pedido; DECLINED mantém CONFIRMED e saldo reduzido, persistindo a tentativa; PENDING como resultado financeiro é falha inesperada. Antes do retorno, flush valida as alterações e o commit da transação encerra o conjunto. Falha inesperada, overflow ou erro depois do estorno/devolução faz rollback de todos os efeitos locais daquele cancelamento. O valor do estorno vem do pagamento original, e quantidades vêm dos itens do pedido, sem aceitar valor ou titular no corpo.

PaymentService ganha dois contratos, sem expor entidade/repository: refundForOrder e findApprovedRefundForOrder. Pedidos não consulta repositories financeiros/estoque. A sequência é pedido → pagamento → produtos em ordem fixa de ID; os locks permanecem até commit/rollback, com espera máxima de cinco segundos por aquisição. A compra mantém produtos → novo pedido/pagamento: cancelamento não trabalha sobre pedido ainda não confirmado pela transação de compra. Testes verificam compra concorrente e cancelamentos de pedidos distintos com produtos compartilhados, sem presumir eliminação universal de deadlocks.

Não há biblioteca, nova tabela ou migração nesta etapa. Estado/datas/versão de orders, tentativas de refunds e índice parcial de um APPROVED por pagamento já existiam. Reutilizamos a stack verificada e o protocolo de inventory/payment. Esta decisão adiciona a coordenação comercial e suas entradas protegidas.

## Contrato HTTP e repetições

Retornamos 200 com CancellationResponse (order e refund), Cache-Control no-store, tanto ao processar quanto ao encontrar pedido já cancelado. Recusa também retorna 200: a solicitação foi processada e seu resultado está em refund.status DECLINED/order.status CONFIRMED. O consumidor deve examinar ambos; 200 não promete que o cancelamento foi aprovado. Sem autenticação é 401; cliente em rota administrativa 403; ausência/titularidade 404; ID malformado 400; inelegibilidade/disputa 409; erro inesperado 500 seguro.

Não exigimos Idempotency-Key aqui: após sucesso, CANCELED impede repetir efeitos e o índice financeiro reforça a unicidade. É idempotência do efeito bem-sucedido, não reapresentação de um JSON congelado. Consulta a pedido já cancelado retorna estado/estorno atuais, sem promessa de igualdade byte a byte. Depois de uma recusa, outra solicitação é nova tentativa de negócio; pode gerar outra recusa ou um sucesso. Se duas solicitações aguardam e a primeira é recusada, a segunda pode tentar novamente. Não fazemos retry automático nem bloqueamos para sempre um pedido pela recusa.

O recibo de compra da etapa 9 não é alterado: seu replay continua mostrando a compra original, enquanto GET do pedido mostra o cancelamento atual. Isso impede que uma repetição de compra após cancelamento reabra o pedido ou cobre novamente.

## Garantias, vantagens e limitações

O lock do pedido centraliza a decisão, tornando simples impedir duas devoluções; o índice parcial impede dois estornos aprovados, e @Version permanece como defesa adicional. Recusas são investigáveis e não destroem a confirmação. Produtos desativados recebem unidades de volta; preço atual do catálogo não muda o valor estornado. Nenhuma rota financeira avulsa é aberta.

O custo é serialização por pedido, espera por pagamento/estoque e consultas adicionais para montar resposta. Cinco segundos limitam cada lock, não a duração global da transação/lote. O disponível tem limite int: se um ajuste administrativo deixou saldo no máximo, a devolução pode falhar e desfazer o estorno local, exigindo conciliação operacional do estoque. Não há estorno/cancelamento parcial, prazo de arrependimento, logística de devolução, entrega ou auditoria inviolável de quem solicitou. Há tentativas financeiras com datas/códigos, mas falhas inesperadas são logs e rollback, não tentativas comerciais persistidas.

Os contratos Java internos confiam no chamador; autorização administrativa é aplicada pelo filtro HTTP. SQL privilegiado ou chamadas internas que alterem estado fora da orquestração podem produzir inconsistências que o cancelamento não repara automaticamente. Pedido já cancelado não é usado como gatilho de reconciliação financeira. Não há retenção/limpeza nova, refresh de token ou mudança de stack.

Simulador é local/imediato. Um provedor real pode ter estornado antes de uma falha local: rollback não desfaz esse efeito e um novo UUID em retry pode estornar novamente. Não manter chamada remota lenta sob esses locks nem concluir que a interface sozinha resolve a migração. Resultado desconhecido, idempotência externa, reconciliação/webhooks e coordenação diferente serão necessários na V2.

## Quando reconsiderar

Reavaliar chave por tentativa se consumidores precisarem distinguir retransmissão de uma recusa de nova tentativa deliberada. Introduzir trilha do solicitante, limites de tentativas e regras de elegibilidade conforme requisitos comerciais. Medir contenção antes de mudar timeout ou protocolo; aprofundar alternativas na etapa 12. Novos depósitos, devoluções parciais, entrega e integração externa exigirão novos estados e contratos.

## Validação

`clean verify` aprovado com 219 testes, sem falhas/erros/ignorados: 197 anteriores e 22 de cancelamento. Stack/schema mantidos. Casos cobrem titularidade/perfis, sucesso/repetição, recusa seguida de nova tentativa, produto desativado, preço original, estados/pagamentos inelegíveis, erro do processador, overflow e falha após devolução/flush com rollback integral. O spy usado para provocar falha foi configurado no alvo do proxy, mantendo a transação real do fluxo.

Disputas PostgreSQL verificadas por pg_blocking_pids: titular e administrador com um sucesso/uma devolução, primeira recusa e segunda aprovação, dois pedidos com produtos compartilhados, compra concorrente ao cancelamento e timeout 409 sem tentativa financeira. O replay de compra permaneceu original enquanto o GET mostrou o cancelamento atual.

JAR via HTTP real: 401 sem token, 404 para outro cliente e 403 em rota administrativa sem perfil; recusa 200 manteve CONFIRMED e estoque reduzido; reinício com simulador aprovando permitiu nova tentativa, estorno do valor original e devolução mesmo com produto desativado. Repetições/simultaneidade retornaram o mesmo estorno, e ADMIN cancelou pedido alheio autorizado. Banco do probe confirmou três pedidos cancelados, três estornos aprovados e uma recusa, com saldos repostos. OpenAPI documentou as duas rotas.

Schemas temporários removidos, nenhum estorno de validação deixado em public; PostgreSQL parado com volume preservado. As sete migrações existentes continuaram válidas; não criamos migração vazia. Logs e execução no README.

Referências: [bloqueios do PostgreSQL](https://www.postgresql.org/docs/18/explicit-locking.html) e [Lock no Spring Data JPA](https://docs.spring.io/spring-data/jpa/reference/jpa/locking.html).
