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
| `ChatClient` com system prompt, ferramentas e advisors | [AgenteConfig](src/main/java/com/exemplo/agente/agente/AgenteConfig.java) |
| O fluxo de uma pergunta | [AgenteService](src/main/java/com/exemplo/agente/agente/AgenteService.java), [ChamadaAoModelo](src/main/java/com/exemplo/agente/agente/ChamadaAoModelo.java) |
| Ferramentas (`@Tool`) como adaptadores finos, com o cliente vindo do login (`ToolContext`) | [PedidoTools](src/main/java/com/exemplo/agente/agente/ferramentas/PedidoTools.java), [ContextoAgente](src/main/java/com/exemplo/agente/agente/ContextoAgente.java) |
| Ação sensível em duas etapas: cancelamento só é confirmado numa mensagem seguinte | [CancelamentoService](src/main/java/com/exemplo/agente/pedido/CancelamentoService.java) |
| Registro automático das ferramentas chamadas (Decorator) | [FerramentaRegistrada](src/main/java/com/exemplo/agente/agente/ferramentas/FerramentaRegistrada.java) |
| Resposta estruturada (JSON convertido para record) | [RespostaAgente](src/main/java/com/exemplo/agente/agente/RespostaAgente.java) |
| Streaming (Server-Sent Events) | [AgenteController](src/main/java/com/exemplo/agente/web/AgenteController.java) |
| Memória de conversa no banco | `MessageChatMemoryAdvisor` + repositório JDBC |
| RAG em três modos (Strategy): ferramenta, advisor e avançado | [rag](src/main/java/com/exemplo/agente/agente/rag), [BuscaPoliticas](src/main/java/com/exemplo/agente/agente/rag/BuscaPoliticas.java) |
| Ingestão incremental de Markdown e PDF, um leitor por formato (Strategy), sem transação longa | [ingestao](src/main/java/com/exemplo/agente/ingestao), [documentos](src/main/resources/documentos) |
| Prompts em arquivos `.st` | [prompts](src/main/resources/prompts), [Prompts](src/main/java/com/exemplo/agente/agente/Prompts.java) |
| Guardrail de entrada e regras sobre a resposta (Chain of Responsibility) | [guardrail](src/main/java/com/exemplo/agente/agente/guardrail) |
| Falhar rápido e modelo reserva | [GeminiConfig](src/main/java/com/exemplo/agente/agente/modelo/GeminiConfig.java), [ExecucaoComReserva](src/main/java/com/exemplo/agente/agente/modelo/ExecucaoComReserva.java) |
| Provedor do modelo isolado atrás de uma interface | [ProvedorDoModelo](src/main/java/com/exemplo/agente/agente/modelo/ProvedorDoModelo.java) |
| Cliente logado resolvido na camada web, sem Spring Security no agente | [UsuarioDaLoja](src/main/java/com/exemplo/agente/seguranca/UsuarioDaLoja.java), [ClienteAtendido](src/main/java/com/exemplo/agente/agente/ClienteAtendido.java) |
| Configuração tipada e validada | [AgenteProperties](src/main/java/com/exemplo/agente/agente/AgenteProperties.java) |
| Limite de perguntas por usuário (429 com `Retry-After`) | [LimiteDeUso](src/main/java/com/exemplo/agente/web/LimiteDeUso.java) |
| Servidor MCP expondo a consulta às políticas | [McpConfig](src/main/java/com/exemplo/agente/mcp/McpConfig.java) |
| Cliente MCP consumindo outro sistema (a transportadora), atrás de uma ferramenta local que confere o dono do pedido | [EntregaTools](src/main/java/com/exemplo/agente/agente/ferramentas/EntregaTools.java), [ClienteTransportadora](src/main/java/com/exemplo/agente/transportadora/ClienteTransportadora.java), [transportadora-mcp](transportadora-mcp) |
| Erros no formato RFC 9457 (problem+json) | [TratamentoDeErros](src/main/java/com/exemplo/agente/web/TratamentoDeErros.java) |
| Métricas (tokens, latência, ferramentas, guardrails, reserva) e tracing | [MetricasAgente](src/main/java/com/exemplo/agente/observabilidade/MetricasAgente.java), Zipkin |
| Testes sem modelo (rápidos) e com modelo, incluindo avaliação com modelo como juiz | [src/test](src/test/java/com/exemplo/agente) |

## Estrutura

Pacotes por funcionalidade, não por camada (`controller`, `service`...): o que muda junto fica junto.

```
com.exemplo.agente
├── agente/              o agente: fluxo da pergunta, montagem do ChatClient, configuração, prompts
│   ├── ferramentas/     ferramentas de pedido e de entrega, e o registro das chamadas (Decorator)
│   ├── guardrail/       guardrail de entrada e regras sobre a resposta (Chain of Responsibility)
│   ├── modelo/          o provedor (interface + Gemini), falhas passageiras, reserva
│   └── rag/             modos de RAG (Strategy), busca e ferramenta de políticas
├── pedido/              domínio: Pedido, status, cancelamento em duas etapas. Não conhece o agente
├── ingestao/            um leitor por formato e o repositório dos trechos no pgvector
├── web/                 HTTP: controller (resolve o cliente logado), erros, limite de uso
├── seguranca/           usuários e o cliente de cada um
├── transportadora/      cliente MCP do sistema da transportadora (o único que conhece o protocolo)
├── mcp/  observabilidade/
```

O [transportadora-mcp](transportadora-mcp) é um projeto separado, que faz o papel do sistema de outra empresa:
um servidor MCP com a ferramenta `rastrearEntrega`, com dados fixos para os pedidos 1 a 4.

As dependências apontam para dentro: `web` usa `agente`, `agente` usa `pedido`, e `pedido` não usa ninguém.
O agente recebe o cliente como valor simples (`ClienteAtendido`) e não conhece o Spring Security; só o
pacote `agente/modelo` conhece o Gemini.
As regras de negócio (quem pode cancelar o quê e quando) ficam no domínio; as ferramentas só traduzem
o resultado em orientação para o modelo, como um controller traduz para HTTP.

Padrões usados, cada um resolvendo um problema que existia no código:

- **Strategy** ([EstrategiaRag](src/main/java/com/exemplo/agente/agente/rag/EstrategiaRag.java)): cada modo de RAG diz quais ferramentas,
  advisors e instruções acrescenta. Substituiu um `switch` sobre o modo, repetido em duas classes.
- **Chain of Responsibility** ([PosProcessadorResposta](src/main/java/com/exemplo/agente/agente/guardrail/PosProcessadorResposta.java)):
  a resposta passa por cada regra na ordem do `@Order`. Uma regra nova é só mais um bean.
- **Decorator** ([FerramentaRegistrada](src/main/java/com/exemplo/agente/agente/ferramentas/FerramentaRegistrada.java)): envolve todas as
  ferramentas para registrar a chamada. Antes, cada ferramenta precisava lembrar de se registrar.
- **Strategy, de novo** ([LeitorDeDocumento](src/main/java/com/exemplo/agente/ingestao/LeitorDeDocumento.java)): um leitor por formato.
  Um formato novo é um leitor novo, sem mexer na ingestão.
- **Fábrica de bean** ([AgenteConfig](src/main/java/com/exemplo/agente/agente/AgenteConfig.java)): o `ChatClient` é montado uma vez, como bean;
  quem o usa não sabe como ele foi configurado.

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
    E <--> T[rastrearEntrega: confere o dono e chama a transportadora via MCP]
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

Para o rastreio de entregas, suba também a transportadora, em outro terminal (porta 8090; endereço
em `TRANSPORTADORA_URL`). Sem ela, o agente funciona e só responde que o rastreio está indisponível:

```bash
mvn -f transportadora-mcp/pom.xml spring-boot:run
```

Usuários de exemplo (Basic Auth): `ana` / `ana123` (cliente 42, pedidos 1 a 3) e `bruno` / `bruno123`
(cliente 7, pedido 4).

A pasta [http](http) tem uma requisição para cada cenário, agrupadas por arquivo, e roda direto no IntelliJ
(escolha o ambiente `local`, definido em [http-client.env.json](http/http-client.env.json), com os usuários
em Basic Auth já codificados em Base64):

- [consulta.http](http/consulta.http): consulta, streaming, pergunta sem ferramenta e memória de conversa;
- [seguranca.http](http/seguranca.http): isolamento entre clientes, 401, guardrail de entrada e validação;
- [cancelamento.http](http/cancelamento.http): cancelamento em duas etapas e regras de negócio;
- [rag.http](http/rag.http): perguntas sobre as políticas;
- [mcp-servidor.http](http/mcp-servidor.http): o protocolo MCP passo a passo, chamando o nosso servidor;
- [mcp-cliente.http](http/mcp-cliente.http): rastreio de entregas pela transportadora.

Exemplo com curl:

```bash
curl -u ana:ana123 -H 'Content-Type: application/json' http://localhost:8080/agente \
  -d '{"conversaId":"minha-conversa","mensagem":"Qual o prazo de entrega para o Sul?"}'
```

Para ver o que aconteceu por dentro:

- **Log:** cada ida e volta com o modelo (`SimpleLoggerAdvisor`, em DEBUG).
- **Zipkin:** http://localhost:9411, com a árvore de chamadas de cada pergunta (HTTP, modelo, ferramentas, banco).
- **Métricas:** `/actuator/metrics/<nome>` (com Basic Auth):
  - `gen_ai.client.token.usage`: tokens por modelo e tipo (input/output), inclusive os embeddings;
  - `gen_ai.client.operation`: latência das chamadas ao modelo;
  - `spring.ai.tool`: chamadas e tempo de cada ferramenta;
  - `agente.modelo.reserva`, `agente.guardrail` (tag `tipo`), `agente.limite.excedido`, `agente.resposta.invalida`.
- **Logs:** cada ferramenta chamada aparece como `Ferramenta chamada pelo modelo: <nome> <parâmetros> [cliente N]`.

### Configurações principais

Em [application.properties](src/main/resources/application.properties), lidas pelo
[AgenteProperties](src/main/java/com/exemplo/agente/agente/AgenteProperties.java) (valor inválido impede a subida):

| Propriedade | Padrão | Para quê |
|---|---|---|
| `spring.ai.google.genai.chat.options.model` | `gemini-3.5-flash-lite` | Modelo principal (ou variável `GEMINI_MODEL`) |
| `agente.modelo.reserva` | `gemini-3-flash-preview` | Modelo usado quando o principal falha por cota, 5xx ou tempo; vazio desliga |
| `agente.modelo.timeout` | `30s` | Tempo máximo de cada chamada ao modelo |
| `agente.rag.modo` | `ferramenta` | `ferramenta`, `advisor` ou `avancado` (ver abaixo) |
| `agente.rag.busca.top-k` / `agente.rag.busca.limiar` | `3` / `0.5` | Trechos por busca e similaridade mínima, nos três modos |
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
mvn test -f transportadora-mcp/pom.xml   # o servidor MCP da transportadora, chamado por um cliente MCP de verdade
```

- **Rápidos:** API (401, 400, guardrail, MCP), ferramentas e isolamento entre clientes, modelo reserva
  com erros simulados, `acaoSugerida`, guardrail de saída, ingestão, prompts, limite de uso e o
  rastreio (pedido de outro cliente não chega à transportadora; transportadora fora do ar vira orientação).
- **Com modelo** (`@Tag("modelo")`):
  - [AgenteComModeloTest](src/test/java/com/exemplo/agente/AgenteComModeloTest.java): cenários de segurança e
    de cancelamento conferidos no banco, não no texto;
  - [AvaliacaoRagTest](src/test/java/com/exemplo/agente/AvaliacaoRagTest.java): outro modelo julga se cada
    resposta é relevante e fiel aos trechos da política (`RelevancyEvaluator` e `FactCheckingEvaluator`).
    Rode com `-Dagente.rag.modo=avancado` para comparar os modos;
  - [ModeloReservaComModeloTest](src/test/java/com/exemplo/agente/ModeloReservaComModeloTest.java): garante que
    o modelo reserva chama as ferramentas em vez de responder de memória.

O CI ([.github/workflows/testes.yml](.github/workflows/testes.yml)) roda os testes rápidos dos dois projetos em todo push.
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
- **Ferramenta de terceiro passa por um adaptador local.** As ferramentas do servidor MCP da
  transportadora não vão direto para o modelo (`spring.ai.mcp.client.toolcallback.enabled=false`): ela
  aceita qualquer número de pedido. A `rastrearEntrega` local confere o dono pelo `ToolContext` e só então
  chama o servidor, como as ferramentas de pedido. Isso também impede o nosso servidor MCP de
  reexpor as ferramentas da transportadora.
- **Conteúdo remoto é dado, não instrução.** O texto da transportadora volta ao modelo com o aviso de
  que é só informação da entrega (contra prompt injection vinda de outro sistema), e a transportadora
  fora do ar vira uma orientação ("rastreio indisponível"), não um erro da pergunta inteira.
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
- **Chamada remota não fica dentro de transação.** Gerar embeddings é lento; uma transação aberta
  durante isso segura uma conexão do banco. A ingestão grava a versão nova e só então apaga a antiga:
  se a geração falhar, a antiga continua respondendo.
- **Opcional enum em ferramenta:** o Gemini manda `""` para "sem filtro", e `""` não converte para enum.
  A `buscarPedidos` recebe texto e converte de forma tolerante.
- **Avaliação com modelo como juiz:** os avaliadores do Spring AI só aprovam quando o juiz responde
  exatamente "yes", então os prompts em português pedem YES ou NO.

## Próximos passos (fora do escopo)

Ficaram de fora por acrescentar infraestrutura sem ensinar algo novo de IA:

- OAuth2/JWT no lugar dos usuários em memória;
- cancelamentos pendentes e limite de uso no Redis, para várias instâncias;
- Flyway para versionar o banco;
- guardrail no streaming (conferir o texto em blocos antes de enviar);
- gravar na memória a resposta que o cliente recebeu quando o guardrail a troca;
- autenticação entre o agente e a transportadora (no exemplo, o servidor MCP é aberto);
- multimodal (foto do produto com defeito), roteamento entre agentes, página de chat e
  cache de contexto do Gemini.

