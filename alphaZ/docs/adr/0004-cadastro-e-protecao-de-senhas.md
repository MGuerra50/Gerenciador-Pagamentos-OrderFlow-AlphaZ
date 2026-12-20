# ADR 0004 — Cadastro, unicidade e proteção de senhas

Data: 2026-12-15. Situação: aceita para a etapa 3.

## Problema e caso comercial

Um cliente precisa criar sua conta sem duplicar identidade, expor sua senha ou atribuir a si mesmo privilégios administrativos. Reenvios e solicitações simultâneas devem produzir resultados coerentes.

## Alternativas

- Checar e-mail apenas na aplicação ou impor também unicidade no PostgreSQL.
- Expor a entidade ou usar DTOs de entrada/saída distintos.
- BCrypt, Argon2 ou PBKDF2 para senha; não usar texto puro nem hash rápido genérico.
- Documentação manual ou OpenAPI gerado do contrato.

## Decisão e justificativa

Implementar cadastro em `identity`: controller recebe/valida HTTP, service coordena o caso de uso e repository persiste. `V1__create_users.sql` cria `users` com UUID, nome, e-mail, hash, perfil e data. UUID é gerado pelo Hibernate; a data usa o relógio da aplicação. Não expor a entidade nem criar consulta pública de contas nesta etapa.

Remover espaços externos de nome/e-mail e tratar o e-mail sem distinção de maiúsculas: aplicação normaliza com `Locale.ROOT` e o índice único `uk_users_email` usa `lower(email)`. A consulta prévia melhora a resposta, mas o índice é a autoridade sob concorrência. `saveAndFlush` força a verificação antes de sair do service; somente a violação desse índice vira conflito de e-mail. Outras falhas não são disfarçadas como duplicidade. O uso é transacional e falhas provocam rollback.

Usar Spring Security Crypto 7.2.0, gerenciado pelo Boot, com BCrypt de custo 12 e prefixo `{bcrypt}` por `DelegatingPasswordEncoder`. Argon2 é uma alternativa a reconsiderar; BCrypt já está disponível nessa biblioteca e atende à etapa com configuração pequena. Validar mínimo de 8 caracteres e máximo de 72 bytes UTF-8, sem normalizar a senha. O custo 12 é um ponto inicial, não um dimensionamento de capacidade.

O cadastro sempre cria `CUSTOMER`. Campos desconhecidos, incluindo `role`, são rejeitados. A resposta não contém senha/hash; o DTO de entrada é write-only para senha e tem `toString` redigido. Erros 400/409 usam Problem Details sem valores rejeitados. Restringir logs web a INFO evita diagnóstico detalhado de entradas mesmo com DEBUG geral habilitado.

Usar Bean Validation e springdoc 3.2.1, versão indicada para Boot 4.2. A dependência springdoc tem versão explícita porque não é gerenciada pelo Boot. `/v3/api-docs` e `/swagger-ui/index.html` documentam o cadastro; o cabeçalho Location identifica o recurso, sem oferecer GET público nessa URI.

## Vantagens e garantias

Unicidade inclusive com cadastros simultâneos; perfil definido no servidor; armazenamento somente do hash; contrato claro e erros consistentes. Testes verificam resposta, persistência, concorrência, limites UTF-8, tentativa de elevar perfil, documentação e ausência das senhas de teste em respostas/logs capturados.

## Desvantagens e limitações

BCrypt consome CPU, tem limite de 72 bytes e o hash ocorre dentro da transação do cadastro, podendo ocupar conexão durante o processamento. UUID usa mais espaço que um inteiro sequencial. Case-insensitive para todo e-mail é uma escolha do produto; não implementamos todas as particularidades possíveis de endereços internacionais. Rejeitar campos desconhecidos dá feedback claro, mas exige coordenação com consumidores que enviem propriedades extras.

O 409 revela que um e-mail já está cadastrado. Não há confirmação de e-mail, recuperação de senha, limitação de abuso ou autenticação JWT ainda. O hash não protege transporte sem HTTPS nem equivale a criptografia reversível. Testes mutáveis usam schema aleatório por execução, apagado no final, mas ainda compartilham servidor e usuário local com desenvolvimento; uma interrupção pode deixar um schema temporário.

## Primeiro administrador e reconsideração

Na etapa 4, implementar provisionamento administrativo por operação explícita e restrita, fora do cadastro público, sem credencial fixa, promoção automática por e-mail ou perfil enviado pelo cliente. Definir execução única/idempotente e origem segura das credenciais junto à implementação; não existe administrador criado automaticamente nesta etapa.

Revisitar hash/custo diante de requisitos de segurança ou carga medida; política de identidade diante de endereços internacionais; exposição de duplicidade e controles de abuso antes de uso comercial; isolamento descartável/Testcontainers para CI e testes mais amplos.

## Validação

`clean verify`: 18 testes aprovados, incluindo requests simultâneas com resultados 201/409 e um único registro. O índice também foi exercitado diretamente com e-mail em outra capitalização. Schemas dos testes de cadastro são exclusivos e removidos após execução. V1 aplicada pelo Flyway e mapeamento validado pelo Hibernate em teste e desenvolvimento. Verificação HTTP real confirmou 201/400/409 e documentação acessível; os dados temporários foram removidos.

Referências: [senhas no Spring Security](https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html) e [compatibilidade springdoc](https://springdoc.org/index.html#what-is-the-compatibility-matrix-of-springdoc-openapi-with-spring-boot).

Evolução em 2026-12-16: login JWT, autorização, estado da conta e provisionamento explícito do primeiro administrador foram entregues na etapa 4. Limitações atuais e escolhas estão no [ADR 0005](0005-autenticacao-jwt-e-primeiro-administrador.md); o cadastro público continua restrito a CUSTOMER.
