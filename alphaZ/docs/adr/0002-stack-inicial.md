# ADR 0002 — Stack inicial e dependências

Data: 2026-12-15. Situação: aceita para a etapa 1.

## Problema

O projeto gerado declara Java 25 e Spring Boot 4.2.0; o contexto anterior sugeria Java 21. Precisamos executar uma combinação compatível e evitar dependências e alterações sem benefício demonstrável.

## Alternativas

- Manter Java 25 e Spring Boot 4.2.0, confirmando compatibilidade e execução.
- Usar Java 21 ou outra linha do Spring Boot, caso exista requisito de plataforma ou dependência incompatível.
- Instalar Maven globalmente ou usar o Wrapper já incluído.
- Manter Lombok para reduzir código repetitivo ou usar Java explícito e records onde apropriado.

## Decisão e justificativa

Manter Java 25 e Spring Boot 4.2.0. A documentação oficial consultada informa suporte do Boot 4.2.0 a Java 17–27 e Maven a partir de 3.6.3. O ambiente possui Oracle JDK 25.0.2 e o Wrapper fixa Maven 3.10.2, que requer Java 8 ou superior. Não há incompatibilidade declarada que justifique trocar essas versões nesta etapa.

Usar o Wrapper 3.3.4 existente, com Maven 3.10.2. Manter o parent do Spring Boot gerenciando versões de bibliotecas e plugins; não fixar versões transitivas sem motivo. O parent também configura a compilação de acordo com `java.version`.

Manter Web MVC, o starter de testes correspondente e DevTools opcional em runtime para desenvolvimento. Remover Lombok e suas configurações de annotation processor, pois nenhuma classe o utiliza. O build passa a usar a configuração de compilador herdada do parent. Novas dependências serão justificadas e verificadas na etapa em que forem necessárias.

Padronizar a identificação: `groupId=com.alphaz`, `artifactId=orderflow`, nome OrderFlow, pacote raiz `com.alphaz.orderflow`. Isso elimina a repetição e letras maiúsculas do pacote gerado, mantendo a pasta local `alphaZ`.

O primeiro build passou, mas o Mockito transitivo tentou carregar seu agente dinamicamente e apresentou erro. Seguir sua orientação para Java 21+: localizar o JAR com o goal `properties` do Maven Dependency Plugin e carregar o agente na JVM dos testes pelo Surefire. Ambos usam versões gerenciadas pelo Boot. A alternativa de permitir carregamento dinâmico continuaria dependente desse mecanismo. Não adicionar biblioteca de mocks nem usar caminhos absolutos da máquina no POM.

## Vantagens e garantias esperadas

Reutiliza o JDK instalado, fixa a versão de Maven e reduz configuração sem uso. O gerenciamento do Boot evita escolher manualmente cada versão transitiva. O Wrapper dispensa instalação global de Maven, mas continua exigindo um JDK compatível.

## Desvantagens e limitações

O artefato compilado para Java 25 exige runtime compatível; uma máquina apenas com Java 21 não poderá executá-lo. Sem Lombok, classes futuras poderão exigir métodos explícitos. O primeiro build precisa baixar Maven e dependências. Compatibilidade declarada não substitui build/testes e não garante suporte de bibliotecas ainda não adicionadas.

A inicialização explícita do agente acrescenta configuração de teste e vale para o executor Maven; execução direta pela IDE pode exigir opção equivalente.

## Quando reconsiderar

Ambiente de implantação limitado a Java 21, biblioteca necessária sem suporte, vulnerabilidade relevante ou atualização de manutenção podem justificar revisão. Reintroduzir Lombok só se houver ganho concreto frente a records e código explícito, avaliando impacto em entidades e ferramentas.

## Validação

`java -version`, `javac -version` e `mvnw.cmd -v` identificaram JDK 25.0.2 e Maven 3.10.2. Dependências resolvidas e `clean verify` aprovado com um teste, sem falhas, erros ou testes ignorados. O JAR iniciou o servidor e respondeu HTTP. O segundo build não apresentou tentativa de carregamento dinâmico do agente; permaneceu apenas o aviso informativo da JVM sobre compartilhamento de classes durante instrumentação.

Para contornar a falha TLS deste ambiente, o processo Maven usou `Windows-ROOT` como truststore, sem desativar validação TLS nem modificar certificados do JDK. O cache ficou isolado no projeto. Essas opções locais estão no README e não foram adicionadas ao POM. Bibliotecas futuras continuam pendentes de verificação específica.

Fontes oficiais consultadas em 2026-12-15: [requisitos do Spring Boot](https://docs.spring.io/spring-boot/system-requirements.html) e [notas do Maven 3.10.2](https://maven.apache.org/docs/3.10.2/release-notes.html).

Referência para instrumentação: [documentação mantida no código do Mockito, seção 0.3](https://github.com/mockito/mockito/blob/main/mockito-core/src/main/java/org/mockito/Mockito.java).
