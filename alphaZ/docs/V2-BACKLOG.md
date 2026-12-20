# V2 orientada a problemas

A V1 termina como monólito modular. Microsserviços, Kafka e Redis da hipótese do diagrama não foram implementados nem são destinos obrigatórios. Evoluir exige problema demonstrado, alternativas e nova decisão registrada.

## Provedor financeiro real

Sinal: negócio precisa cobrar fora do simulador e lidar com timeout, webhook ou confirmação tardia. Hoje a transação é local/imediata; um HTTP remoto poderia efetivar pagamento sem devolver resposta, e rollback não desfaria dinheiro externo.

Definir estados pendentes/desconhecidos, chave estável no provedor, reconciliação, webhooks autenticados, retries limitados e compensações. Comparar orquestração no monólito com processamento assíncrono antes de separar processos. Não colocar simplesmente uma chamada HTTP sob os locks atuais. Se houver eventos, avaliar outbox/transporte/entrega repetida segundo requisitos; Kafka não é pré-requisito automático.

## Reserva de estoque com prazo

Sinal: carrinho persistente, pagamento demorado, múltiplos depósitos ou expiração. O disponível atual só é reduzido/resolvido na mesma transação; não identifica reserva durável em trânsito.

Modelar dono, quantidade, estado, expiração e reconciliação de reservas. Comparar tabela de reservas no mesmo banco com outro serviço. Testar compra/cancelamento/expiração concorrentes e compensações; coordenação por banco único deixaria de cobrir serviços independentes.

## Contenção e consultas sob carga

Sinal: espera por produto, pool saturado, conflitos, scans/sorts ou páginas grandes medidos. Locks atuais serializam até edição de descrição do mesmo produto. Offset não congela páginas e não limita custo total de contagem.

Medir planos, duração de transações, espera, throughput e percentis. Comparar UPDATE condicional, otimismo, separação de estoque e índices. Considerar cursor para navegação consistente e modelos de leitura para extrato global. Cache só quando houver benefício medido e política de invalidação; Redis não substitui integridade/transação.

## Retenção e evolução do contrato

Sinal: volume de recibos, privacidade, clientes com contratos incompatíveis ou automação de retries. V1 retém chaves/JSON sem limpeza; apagar a chave permite nova compra. detail ainda é texto humano; 409 agrega causas distintas.

Definir janela de proteção, arquivamento/limpeza segura, versionamento de recibos e códigos de negócio estáveis. Testar reenvio após expiração e versões antigas. Comparar evolução compatível de DTO com nova versão de API antes de reescrever recibos armazenados.

## Identidade e proteção contra abuso

Sinal: uso público comercial ou exigência de recuperação/controle de sessões. V1 usa JWT curto e estado/perfil atual por requisição, sem refresh/revogação individual/fluxos de e-mail.

Definir rate limit, políticas de recuperação/verificação, rotação, sessão e gestão de segredos. Comparar provedor de identidade estabelecido com evolução do módulo. Medir custos e ameaças relevantes; não criar protocolo criptográfico próprio.

## Auditoria, operação e limites comerciais

Sinal: exigência de estorno parcial, moeda adicional, fiscal/contábil, rastreio de movimentação ou SLA. Histórico atual é consulta da aplicação, não conciliação nem trilha inviolável.

Especificar regras/garantias antes de escolher tecnologias. Implementar backups/restauração, observabilidade, controles operacionais, separação de privilégios e requisitos de dados reais. Compose local não oferece alta disponibilidade ou plano de desastre.

## Critério para separar um módulo

Separar quando ownership, escala, disponibilidade ou ritmo de entrega independentes justificarem o custo. Explicitar o que perde atomicidade, como autentica comunicações, como observa/reconcilia falhas e como evolui contratos. Uma divisão de pacotes sem essas respostas não é uma estratégia de microsserviços.
