# agente-pedidos

Projeto de estudo de **Spring AI**: um agente de atendimento de loja que consulta pedidos, cancela com
confirmação e responde dúvidas sobre as políticas da loja (trocas, entrega e garantia) usando RAG.

Não é um produto. A ideia é ter, num projeto pequeno e com testes, os padrões que um agente de verdade
precisa, e as lições aprendidas no caminho, para consultar ao implementar em um projeto real.

**Stack:** Java 21, Spring Boot 4.0, Spring AI 2.0, Gemini (nível gratuito do Google AI Studio) para chat e
embeddings, Postgres com pgvector, Zipkin, Testcontainers.

## O que tem aqui

| Conceito | Onde |
|---|---|
| `ChatClient` com system prompt, ferramentas e advisors | [AgenteService](src/main/java/com/exemplo/agente/AgenteService.java) |
| Ferramentas (`@Tool`) com o cliente vindo do login, nunca do modelo (`ToolContext`) | [PedidoTools](src/main/java/com/exemplo/agente/PedidoTools.java), [ContextoAgente](src/main/java/com/exemplo/agente/ContextoAgente.java) |
| Ação sensível em duas etapas: cancelamento só é confirmado numa mensagem seguinte | [PedidoTools](src/main/java/com/exemplo/agente/PedidoTools.java), [CancelamentosPendentes](src/main/java/com/exemplo/agente/CancelamentosPendentes.java) |
| Resposta estruturada (JSON convertido para record) | [RespostaAgente](src/main/java/com/exemplo/agente/RespostaAgente.java) |
| Streaming (Server-Sent Events) | [AgenteController](src/main/java/com/exemplo/agente/AgenteController.java) |
| Memória de conversa no banco | `MessageChatMemoryAdvisor` + repositório JDBC |
| RAG em três modos: ferramenta, advisor e avançado | [PoliticaTools](src/main/java/com/exemplo/agente/PoliticaTools.java), [RagAvancado](src/main/java/com/exemplo/agente/RagAvancado.java) |
| Ingestão incremental de Markdown e PDF, com metadados para filtro | [IngestaoDocumentos](src/main/java/com/exemplo/agente/IngestaoDocumentos.java), [documentos](src/main/resources/documentos) |
| Prompts em arquivos `.st` | [prompts](src/main/resources/prompts), [Prompts](src/main/java/com/exemplo/agente/Prompts.java) |
| Guardrail de entrada (dados sensíveis) e de saída (pedido de outro cliente, política sem consulta) | `SafeGuardAdvisor`, [GuardrailSaida](src/main/java/com/exemplo/agente/GuardrailSaida.java) |
| Falhar rápido e modelo reserva | [GeminiConfig](src/main/java/com/exemplo/agente/GeminiConfig.java), [FalhasDoModelo](src/main/java/com/exemplo/agente/FalhasDoModelo.java) |
| Limite de perguntas por usuário (429 com `Retry-After`) | [LimiteDeUso](src/main/java/com/exemplo/agente/LimiteDeUso.java) |
| Servidor MCP expondo a consulta às políticas | [McpConfig](src/main/java/com/exemplo/agente/McpConfig.java) |
| Erros no formato RFC 9457 (problem+json) | [TratamentoDeErros](src/main/java/com/exemplo/agente/TratamentoDeErros.java) |
| Métricas (tokens, latência, ferramentas, guardrails, reserva) e tracing | [MetricasAgente](src/main/java/com/exemplo/agente/MetricasAgente.java), Zipkin |
| Testes sem modelo (rápidos) e com modelo, incluindo avaliação com modelo como juiz | [src/test](src/test/java/com/exemplo/agente) |

## Como funciona uma pergunta

```mermaid
flowchart TD
    A[POST /agente] --> B[Basic Auth: usuário vira cliente]
    B --> C[Limite de uso por usuário]
    C --> D[Guardrail de entrada]
    D --> E[ChatClient: system prompt + memória + ferramentas]
    E <--> F[Gemini]
    E <--> G[buscarPedidos / solicitarCancelamento / confirmarCancelamento]
    E <--> H[consultarPolitica: busca no pgvector]
    E --> I{Falha passageira?}
    I -- sim --> J[Repete no modelo reserva]
    I -- não --> K[Guardrail de saída]
    J --> K
    K --> L[acaoSugerida conferida pelo código]
    L --> M[Resposta JSON]
```

## Como rodar

Pré-requisitos: Java 21, Maven, Docker e uma chave do [Google AI Studio](https://aistudio.google.com/apikey)
(o nível gratuito basta).

```bash
export GEMINI_API_KEY=...   # nunca coloque a chave em arquivos do projeto
mvn spring-boot:run
```

O `spring-boot-docker-compose` sobe o Postgres (pgvector) e o Zipkin do [compose.yaml](compose.yaml) sozinho.
Na primeira subida, os documentos de política são lidos, divididos em trechos e gravados como vetores;
nas seguintes, só os arquivos alterados são reprocessados.

Usuários de exemplo (Basic Auth): `ana` / `ana123` (cliente 42, pedidos 1 a 3) e `bruno` / `bruno123`
(cliente 7, pedido 4).

O arquivo [agente.http](agente.http) tem uma requisição para cada cenário (consulta, streaming, memória,
cancelamento, RAG, guardrail, MCP) e roda direto no IntelliJ. Exemplo com curl:

```bash
curl -u ana:ana123 -H 'Content-Type: application/json' http://localhost:8080/agente \
  -d '{"conversaId":"minha-conversa","mensagem":"Qual o prazo de entrega para o Sul?"}'
```

Para ver o que aconteceu por dentro:

- **Log:** cada ida e volta com o modelo (`SimpleLoggerAdvisor`) e cada ferramenta chamada (`>>> Ferramenta chamada...`).
- **Zipkin:** http://localhost:9411, com a árvore de chamadas de cada pergunta (HTTP, modelo, ferramentas, banco).
- **Métricas:** `/actuator/metrics/<nome>` (com Basic Auth):
  - `gen_ai.client.token.usage`: tokens por modelo e tipo (input/output), inclusive os embeddings;
  - `gen_ai.client.operation`: latência das chamadas ao modelo;
  - `spring.ai.tool`: chamadas e tempo de cada ferramenta;
  - `agente.modelo.reserva`, `agente.guardrail` (tag `tipo`), `agente.limite.excedido`, `agente.resposta.invalida`.

### Configurações principais

Em [application.properties](src/main/resources/application.properties):

| Propriedade | Padrão | Para quê |
|---|---|---|
| `spring.ai.google.genai.chat.options.model` | `gemini-3.5-flash-lite` | Modelo principal (ou variável `GEMINI_MODEL`) |
| `agente.modelo.reserva` | `gemini-3-flash-preview` | Modelo usado quando o principal falha por cota, 5xx ou tempo; vazio desliga |
| `agente.modelo.timeout` | `30s` | Tempo máximo de cada chamada ao modelo |
| `agente.rag.modo` | `ferramenta` | `ferramenta`, `advisor` ou `avancado` (ver abaixo) |
| `agente.limite.perguntas-por-minuto` | `10` | Limite por usuário |

### Os três modos de RAG

- **ferramenta:** o modelo decide quando chamar `consultarPolitica`, inclusive escolhendo o tema
  (trocas, entrega, garantia), que vira filtro nos metadados. Perguntas sobre pedidos não geram busca.
- **advisor:** o `QuestionAnswerAdvisor` busca nas políticas a cada mensagem e injeta os trechos no prompt.
  Simples e previsível, mas paga um embedding por mensagem.
- **avancado:** o `RetrievalAugmentationAdvisor` comprime a pergunta com o histórico, reescreve, gera
  variações e só então busca. Melhora perguntas vagas ("e para o Norte?"), ao custo de 3 chamadas extras
  ao modelo por mensagem.

## Testes

```bash
mvn test            # rápidos: modelo simulado (Mockito), banco no Testcontainers; não precisa de chave
mvn test -Pmodelo   # com o Gemini de verdade: lentos, gastam cota, precisam de GEMINI_API_KEY
```

- **Rápidos:** API (401, 400, guardrail, MCP), ferramentas e isolamento entre clientes, modelo reserva
  com erros simulados, `acaoSugerida`, guardrail de saída, ingestão, prompts e limite de uso.
- **Com modelo** (`@Tag("modelo")`):
  - [AgenteComModeloTest](src/test/java/com/exemplo/agente/AgenteComModeloTest.java): cenários de segurança e
    de cancelamento conferidos no banco, não no texto;
  - [AvaliacaoRagTest](src/test/java/com/exemplo/agente/AvaliacaoRagTest.java): outro modelo julga se cada
    resposta é relevante e fiel aos trechos da política (`RelevancyEvaluator` e `FactCheckingEvaluator`).
    Rode com `-Dagente.rag.modo=avancado` para comparar os modos;
  - [ModeloReservaComModeloTest](src/test/java/com/exemplo/agente/ModeloReservaComModeloTest.java): garante que
    o modelo reserva chama as ferramentas em vez de responder de memória.

O CI ([.github/workflows/testes.yml](.github/workflows/testes.yml)) roda os testes rápidos em todo push.
Os testes com modelo rodam só quando disparados à mão na aba Actions, com o secret `GEMINI_API_KEY`.

## Decisões e lições aprendidas

**Segurança**
- **O cliente nunca é parâmetro de ferramenta.** Ele vem da autenticação, via `ToolContext`. Pedir
  "liste os pedidos do cliente 42" não adianta: o modelo nem tem como passar outro cliente.
- **O modelo não decide sozinho ações irreversíveis.** `solicitarCancelamento` só registra a intenção;
  `confirmarCancelamento` é recusado pelo código se vier na mesma mensagem. Mesmo com "já confirmo" no
  texto, o cancelamento exige uma segunda mensagem.
- **O que o código sabe, o código decide.** `acaoSugerida = CONFIRMAR_CANCELAMENTO` vem do estado real
  da conversa, não da escolha do modelo.
- **Guardrail de saída como segunda camada.** As ferramentas já isolam os clientes, mas a resposta ainda
  é conferida contra o banco antes de sair. Resposta de política sem `consultarPolitica` vira nova
  tentativa e, depois, "fale com o atendimento". O streaming fica sem essa conferência: o texto sai
  antes de estar completo.
- **Chaves só em variáveis de ambiente** (e em secrets no CI).

**Modelo**
- **Nem todo modelo chama ferramentas.** Os modelos "lite" testados como reserva respondiam de memória
  e inventavam prazos e valores ("10 dias úteis", "frete grátis acima de R$ 200"). Teste o modelo
  reserva com o mesmo rigor do principal.
- **O SDK do Gemini repete chamadas sem avisar** (5 tentativas em 429/5xx), e o Spring AI tem o seu
  próprio retry. Somados, uma pergunta chegava a 2 minutos. Aqui o cliente do SDK é criado com uma
  tentativa e timeout, e a recuperação é a troca para o modelo reserva.
- **Resultado de ferramenta precisa ser um objeto JSON** para o Gemini. Com texto puro, ele chegou a
  devolver o resultado da ferramenta como resposta final.
- **O modelo às vezes devolve JSON cortado ou vazio.** Uma nova tentativa resolve quase sempre; a
  métrica `agente.resposta.invalida` mostra a frequência.
- **Nas novas tentativas, o contexto da mensagem é o mesmo.** Com um identificador novo a cada
  tentativa, a repetição conseguiria confirmar um cancelamento pedido na mesma mensagem.
- **Fixe a versão do modelo** em vez de aliases "latest", e espere 503 de alta demanda no nível gratuito.

**Spring e infraestrutura**
- **O `application.properties` é lido como ISO-8859-1.** Acentos em valores precisam de escape `\uXXXX`
  (comentários não importam).
- **No SSE, o Spring tira o charset do `produces`.** Sem definir `text/event-stream;charset=UTF-8` na
  resposta, clientes leem o UTF-8 como Latin-1 ("VocÃª").
- **A coluna `conversation_id` da memória JDBC tem 36 caracteres.** A chave da conversa é um UUID
  gerado de usuário + conversa, que sempre cabe e não mistura usuários.
- **Trocar o modelo de embeddings exige reindexar.** A ingestão guarda o modelo e o hash de cada
  arquivo e reprocessa sozinha quando algum muda.
- **Avaliação com modelo como juiz:** os avaliadores do Spring AI só aprovam quando o juiz responde
  exatamente "yes", então os prompts em português pedem YES ou NO.

## Próximos passos (fora do escopo)

Ficaram de fora por acrescentar infraestrutura sem ensinar algo novo de IA:

- OAuth2/JWT no lugar dos usuários em memória;
- cancelamentos pendentes e limite de uso no Redis, para várias instâncias;
- Flyway para versionar o banco;
- guardrail no streaming (conferir o texto em blocos antes de enviar);
- gravar na memória a resposta que o cliente recebeu quando o guardrail a troca;
- multimodal (foto do produto com defeito), cliente MCP, roteamento entre agentes, página de chat e
  cache de contexto do Gemini.
