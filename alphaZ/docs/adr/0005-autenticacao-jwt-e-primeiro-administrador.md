# ADR 0005 — JWT, autorização e primeiro administrador

Data: 2026-12-16. Situação: aceita para a etapa 4.

## Problema e alternativas

Identificar clientes/administradores sem confiar em IDs ou perfis enviados pelo cliente e impedir uso indevido de contas/permissões antigas. Consideramos sessões HTTP, JWT com permissões congeladas até expirar e JWT com consulta do estado atual da conta. Para JWT, consideramos filtro/biblioteca próprios versus suporte nativo do Spring; para assinatura, segredo compartilhado HS256 versus par RSA RS256.

## Decisão e justificativa

Usar Spring Security 7.2.0 gerenciado pelo Boot 4.2, com os starters Security e Security OAuth2 Resource Server. Este último fornece o processamento de Bearer JWT e Nimbus; não estamos implementando um servidor OAuth2/OIDC completo. Reutilizar validação/filtros do framework reduz código de segurança próprio.

Login em `POST /api/v1/auth/login`: `AuthenticationManager`/`DaoAuthenticationProvider` consultam `DatabaseUserDetailsService` e usam o encoder BCrypt existente. Resposta com token, tipo Bearer e validade nominal de 900 segundos, sem cache. E-mail inexistente, senha incorreta e conta desabilitada retornam a mesma mensagem 401. O provider nativo trata a verificação fictícia de senha para usuário inexistente; não criamos comparação manual.

Assinar em RS256 com chave privada PKCS#8 e validar somente RS256 com chave pública X.509, formando um par RSA de pelo menos 2048 bits. Chaves locais geradas com 3072 bits ficam em `.secrets`, ignoradas pelo Git; testes geram pares temporários sem depender dessas chaves. Persistir o mesmo par mantém tokens válidos após reinício. RSA separa capacidade de assinar da capacidade de verificar, ao custo de gerenciar dois arquivos; HS256 seria mais simples neste monólito.

Claims: `sub` UUID da conta, `iss` emissor, `aud` destinatário, `iat` emissão, `nbf` início e `exp` expiração. O JWT assinado não cifra o payload; não contém senha, hash, e-mail ou perfil. Validar assinatura, emissor, destinatário, datas e identidade obrigatória; tolerância de relógio de 30 segundos. A validade configurável fica entre 1 minuto e 1 hora, padrão 15 minutos. `https://orderflow.local` é apenas o identificador do emissor: não há descoberta de chaves ou chamadas a esse endereço.

Após validar o JWT, buscar conta e perfil atuais no banco. Conta desabilitada/excluída resulta em 401; mudança de perfil altera permissões na próxima requisição. `V2__add_user_enabled.sql` introduz estado habilitado, preservando usuários existentes. `/users/me` obtém a identidade do JWT validado, sem parâmetro de usuário escolhido pelo cliente.

Sem sessão HTTP, login de formulário, Basic ou autenticação por cookie. Desabilitar CSRF é adequado ao transporte exclusivo de Bearer no cabeçalho, sem cookie de autenticação enviado automaticamente pelo navegador. CORS não foi aberto: ainda não existe frontend externo. Se o transporte mudar para cookies, reconsiderar CSRF e CORS.

Cadastro/login são públicos; documentação GET fica acessível localmente; `/users/me` exige autenticação; `/api/v1/admin/**` exige ADMIN. O restante é negado por padrão. Novos endpoints precisarão de política explícita. Erros dos filtros usam `SecurityProblemHandler`; erros do login/controller usam o advice, ambos em Problem Details, com 401 para autenticação e 403 para permissão. Swagger permite informar Bearer nas operações protegidas.

## Primeiro administrador

Provisionamento por perfil explícito `bootstrap-admin`, somente com `web-application-type=none`, usando credenciais temporárias do ambiente. Não há endpoint de criação administrativa nem credencial fixa. O service valida dados e usa lock transacional PostgreSQL para serializar a primeira criação. Repetição da mesma conta ADMIN ativa e mesma senha não altera nada; outro administrador, senha diferente ou tentativa de promover CUSTOMER é recusada. Não serve para recuperar/resetar contas.

## Vantagens, custos e limitações

Contas bloqueadas e permissões alteradas têm efeito imediato sem sessão. O custo é consulta ao banco por requisição autenticada: stateless refere-se à ausência de sessão HTTP, não à ausência de estado persistido. Banco indisponível impede autenticação/autorização; `/me` ainda faz uma consulta adicional para montar a resposta.

Sem refresh token, blacklist, logout com revogação individual ou rotação automática de chaves. Trocar senha não revoga tokens emitidos. Reativar uma conta readmite tokens ainda válidos. A expiração tolera 30 segundos de diferença de relógio; excluir o token no cliente não invalida uma cópia roubada. Substituir o único par de chaves invalida todos os tokens anteriores, sem transição automática. O lock do provisionamento é específico do PostgreSQL.

Ainda faltam HTTPS de implantação, proteção contra abuso, recuperação/validação de e-mail e gestão comercial de chaves/segredos. `.gitignore` não substitui permissões de arquivo ou cofre de segredos. Há estado para bloqueio, mas não criamos endpoints de administração de contas. Rotas administrativas de negócio serão implementadas em suas etapas; a regra ADMIN usa uma rota exclusiva de teste para comprovação.

## Quando reconsiderar e evidências

Reavaliar validação de permissões, armazenamento/rotação de chaves e refresh/revogação ao medir carga, integrar outros serviços ou receber requisitos comerciais. Provedor externo OIDC pode substituir a emissão local se houver necessidade de SSO/federação; JWT isoladamente não resolve esses requisitos.

Build e 43 testes aprovados verificam login, claims, assinatura/adulteração/algoritmo, contas indisponíveis, permissões atuais, ausência de sessão, transporte e bootstrap concorrente/idempotente. Validação CLI real confirmou criação, repetição e recusa de mudança de senha; HTTP confirmou cadastro/login/consulta e 401/403, inclusive token após reinício. Dados administrativos de validação pertenciam a schema temporário, removido ao final, sem criar conta administrativa real por padrão. V1/V2 estão aplicadas em `public`; banco parado com volume preservado. Resultados finais e comandos estão no README.

Referências: [Resource Server JWT](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html) e [DaoAuthenticationProvider](https://docs.spring.io/spring-security/reference/servlet/authentication/passwords/dao-authentication-provider.html).
