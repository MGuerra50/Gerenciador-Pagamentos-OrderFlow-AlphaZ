# ADR 0009 — Processador financeiro e simulador local

Data: 2026-12-18. Situação: aceita para a etapa 8.

## Problema e alternativas

Precisamos exercitar cobranças e estornos aprovados/recusados, preservando registros sem dinheiro real. Regras de persistência não devem conhecer a classe que decide o resultado, nem depender circularmente de pedidos. Uma recusa de negócio precisa permanecer no histórico; falha inesperada pode desfazer a transação local.

Consideramos chamar diretamente o simulador ou injetar interface; resultado aleatório ou configurável; rollback de qualquer recusa ou retorno de decisão persistida; vários pagamentos por pedido ou um pagamento final por pedido; apenas consulta antes de gravar ou uma reivindicação única antes de processar; estorno sem coordenação, versionamento otimista ou bloqueio pessimista. Não há justificativa para SDK financeiro, broker, Redis ou outro framework nesta V1.

## Decisão e justificativa

`payment.api.PaymentProcessor` declara `charge(ChargeCommand)` e `refund(RefundCommand)`. Entradas e `ProcessingResult` são records sem entidades JPA. O resultado exige APPROVED ou DECLINED, referência de até 100 caracteres e código de até 80; null/PENDING são inválidos. As referências são dados técnicos do processador, mantidos internamente, não instruções de negócio. O service depende da interface, e `PaymentConfiguration` fornece `SimulatedPaymentProcessor` por injeção do Spring.

O simulador é imediato, determinístico e sem rede/dinheiro/estado financeiro externo. As propriedades `orderflow.payment.simulator.charge-approved` e `refund-approved` são independentes, ambas true por padrão. Podem ser definidas pelas variáveis SIMULATOR_CHARGE_APPROVED e SIMULATOR_REFUND_APPROVED ao iniciar a aplicação. A configuração é global à instância, não escolhida por requisição. IDs do pagamento/estorno compõem referências reproduzíveis. Testes verificam as quatro combinações e substituem o bean da interface com `@MockitoBean` para falhas e disputas controladas.

V6 cria payments/refunds: UUID, vínculo por UUID/FK, valor NUMERIC(24,2), estado, referência/código do processador, criação/processamento e versão. Não há relações JPA com pedido ou acesso ao repository de outro módulo. Moeda continua BRL implícita no banco e explícita no contrato. Valores são positivos, exatos e limitados como o total do pedido. CHECKs rejeitam estados/resultados incoerentes e valores inválidos, inclusive NaN.

`PaymentService.charge(PaymentRequest)` exige transação externa (MANDATORY). Se já existe pagamento final do pedido com mesmo valor, retorna seu recibo; outro valor ou PENDING gera conflito. Caso contrário, insere PENDING com saveAndFlush antes de chamar o processador. A unicidade `uk_payments_order` impede que dois concorrentes chamem o processador para o mesmo pedido. O perdedor recebe conflito após o concorrente confirmar; não tentamos consultar na transação já invalidada pelo erro SQL. Depois do resultado válido, `complete` grava estado, referência/código e data, e flush verifica a persistência antes do retorno. Retorno não equivale ao commit da transação externa.

Existe somente um pagamento final por pedido, aprovado ou recusado. Pagamento recusado não é reprocessado no mesmo pedido; uma nova compra terá outro pedido. Ainda não é a idempotência da requisição de compra: escopo/chave/conteúdo e retenção serão implementados na etapa 9 e aprofundados na 13. PENDING é uma reivindicação local transitória, não um estado para resposta financeira desconhecida. Pelos caminhos oferecidos, o service conclui ou falha com rollback; SQL direto pode deixar PENDING sem recuperação automática.

`refund(paymentId)` bloqueia o pagamento com PESSIMISTIC_WRITE. Exige pagamento APPROVED; um estorno já APPROVED é retornado sem nova chamada. Caso contrário, cria uma tentativa PENDING com o valor integral e referência do pagamento original, processa e registra o resultado. DECLINED permanece como tentativa e permite nova chamada de negócio; APPROVED encerra o efeito. O índice único parcial `uk_refunds_one_approved` permite várias recusas e no máximo um sucesso por pagamento. Chamadas concorrentes são serializadas no pagamento, e a segunda retorna o sucesso da primeira. Não há retry automático; duas solicitações após recusa podem produzir duas tentativas recusadas legítimas.

Espera por lock foi limitada a cinco segundos por aquisição, inclusive em disputa de unicidade. Não é limite da duração total da transação nem timeout de rede. `@Version` e transições PENDING → resultado final impedem sobrescrita de decisão processada. O pagamento permanece APPROVED após estorno: seu estado registra a cobrança original; a situação do estorno é representada pela tabela refunds, sem uma segunda flag redundante.

## Casos comerciais, garantias e limites

- Cobrança aprovada/recusada: resultado é persistido e retornado; recusa não lança exceção para apagar seu próprio registro.
- Duas cobranças para o mesmo pedido: a reivindicação única acontece antes da chamada; não basta `findByOrderId`. Repetição sequencial com mesmo valor retorna o registro. Concorrência pode gerar conflito e exige nova consulta/tentativa em outra transação.
- Estorno integral aprovado: repetições retornam o mesmo registro; recusas anteriores permanecem. Nenhum método recebe valor arbitrário de estorno.
- Falha inesperada, resultado nulo ou falha posterior no fluxo externo: rollback desfaz os registros locais daquela transação, inclusive após flush. Isso não desfaria um efeito em um provedor real.
- Pagamento de pedido inexistente é recusado por FK antes de chamar o processador. A igualdade entre amount e total, a elegibilidade do pedido, titularidade e o momento de cobrar/estornar são responsabilidade da futura orquestração de pedidos; o módulo financeiro não consulta nem modifica pedido/estoque.

Não há endpoints de pagamento/estorno ou de histórico financeiro nesta etapa. A ausência de endpoint evita contornar compra/cancelamento; services são contratos internos confiados ao chamador. Etapas 9/10 coordenarão autorização, pedido e estoque; a 11 exporá consultas com titularidade. Recibos carregam somente identificadores, valor/moeda, estado/código e datas, sem entidades ou referência técnica do processador. README documenta o contrato interno; OpenAPI continua contendo somente endpoints implementados.

## Vantagens e desvantagens

Interface concentra uma variação real e mantém testes independentes da implementação concreta. Simulação configurável facilita reproduzir falhas sem aleatoriedade. Restrições e locks protegem os efeitos locais entre processos que compartilham o banco/protocolo. O custo é mais tipos para os contratos, espera entre operações do mesmo pagamento e dependência de recursos do PostgreSQL. FKs mantêm acoplamento ao schema monolítico. Não há auditoria inviolável, retenção definida, taxas, parcelas, estorno parcial, reconciliação ou reprocessamento de pagamento recusado no mesmo pedido.

## Evolução externa e quando reconsiderar

Um adaptador externo pode implementar a interface e mapear comandos/resultados, mas a interface atual só representa decisões finais imediatas. Timeout após cobrança pode significar resultado desconhecido, não DECLINED. Serão necessários estados/contratos novos, identificação estável da operação, idempotência do provedor, autenticação, webhooks autenticados, consultas/reconciliação e política de retries.

Não trocar simplesmente o simulador por chamada HTTP sob estes locks: um timeout/rollback local não desfaz cobrança nem impede duplicação. IDs gerados em uma transação abortada podem mudar no retry, portanto não bastam como idempotência externa. A V2 exigirá outra coordenação e reservas apropriadas. Reconsiderar política de um pagamento por pedido, tentativas de recusa, parcialidade e tempo de espera conforme requisitos/medição; manter essa limitação explícita até existir necessidade concreta.

## Validação

`clean verify` aprovado com 162 testes, sem falhas/erros/ignorados: 133 anteriores e 29 novos. Quatro casos unitários exercitam a interface nas combinações de aprovação/recusa; dois de integração verificam a injeção/configuração do simulador real com persistência; 23 casos de integração verificam regras financeiras, repetição, falhas e concorrência com processador substituído por mock. Não houve alteração de dependências/versões.

PostgreSQL real comprovou uma chamada de cobrança entre concorrentes que disputam a reivindicação, um estorno aprovado/chamada entre concorrentes, espera real verificada por `pg_blocking_pids`, recusas preservadas, nova tentativa de estorno após recusa, timeout limitado, rollback após flush/falha, referência original/valor integral, FKs e índice único parcial. Os testes também verificaram que o módulo não altera pedido ou estoque nem expõe endpoints.

JAR iniciou com as seis migrações em public e validação Hibernate. HTTP real confirmou ausência de rotas financeiras avulsas (403) e manteve consultas/titularidade/histórico de pedidos; OpenAPI continuou sem endpoints de pagamento/estorno. As operações financeiras foram exercitadas pelos testes de integração, não por uma rota HTTP nova. Schemas temporários removidos, nenhum pagamento/estorno de validação deixado no desenvolvimento; PostgreSQL parado com volume preservado. Logs e execução no README.

Referências: [índices parciais do PostgreSQL](https://www.postgresql.org/docs/18/indexes-partial.html), [rollback no Spring](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/rolling-back.html) e [substituição de beans em testes](https://docs.spring.io/spring-framework/reference/testing/annotations/integration-spring/annotation-mockitobean.html).
