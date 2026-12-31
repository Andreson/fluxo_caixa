# Research: Controle de Fluxo de Caixa Diário

**Data**: 2026-12-30 | **Spec**: [spec.md](./spec.md)

## D1. "Atualizado até" e "saldo incompleto" sem consultar o PostgreSQL

**Decisão**: sequência contígua por empresa, mais um heartbeat enviado pelo relay.

1. A `core-api` atribui a cada lançamento uma `sequencia` por empresa, incrementando `empresa_sequencia` na mesma transação. O bloqueio da linha dura até o commit, então a sequência não tem buracos e segue a ordem de commit.
2. O evento leva a `sequencia`. O consumidor mantém, em `controle_consolidacao`, a maior sequência contígua aplicada e as que chegaram adiantadas.
3. A cada 15 s, uma das instâncias do relay publica um heartbeat por empresa ativa: última sequência confirmada no PostgreSQL e instante da leitura (`capturadoEm`).
4. Quando a sequência contígua alcança a do heartbeat, `atualizadoAte` recebe `capturadoEm`. Assim o horário avança mesmo sem movimento e nunca ultrapassa uma pendência.
5. A `reports-api` responde `INCOMPLETO` se `atualizadoAte` tiver mais de 60 s ou não existir. Isso cobre evento na DLQ, relay parado e consumidor parado.

**Justificativa**: a leitura detecta a falta de um evento que nunca recebeu, sem acessar a escrita. O heartbeat é metadado de controle e nunca altera saldo, o que preserva o Princípio III.

**Alternativas**: usar o horário do último evento (esconde falhas e congela sem movimento); a `reports-api` consultar o outbox (viola o Princípio III); medir o tamanho da fila (não vê eventos presos no outbox).

**Custo aceito**: os registros de uma mesma empresa são serializados por um bloqueio curto.

## D2. Saldo correto com eventos fora de ordem, duplicados e retroativos

**Decisão**: uma transação MongoDB por evento, sempre iniciada pela escrita em `controle_consolidacao` da empresa. Depois, nesta ordem: deduplicar, gravar o extrato, somar em `totais_diarios` e em `saldo_diario_consolidado` do dia e somar a diferença na abertura e no fechamento dos dias posteriores.

**Justificativa**: a escrita inicial no mesmo documento força conflito entre eventos da mesma empresa, evitando que um dia novo nasça com abertura desatualizada. Conflitos são repetidos pelo driver. Se o estorno chegar antes do original, o original já nasce marcado como estornado ao chegar.

**Alternativas**: calcular a abertura na leitura (custo cresce com o histórico); fila por empresa (complexidade operacional).

## D3. Filtros combinados

**Decisão**: coleção `totais_diarios`, com um documento por empresa, dia, tipo, categoria e meio de pagamento. Substitui os arrays `porCategoria` e `porMeioPagamento` previstos no PRD.

**Justificativa**: atende a qualquer combinação de filtros lendo totais prontos, sem somar lançamentos individuais sob 50 consultas por segundo. Os arrays não atendem a "categoria X paga com PIX".

## D4. Dias alterados após o encerramento

**Decisão**: derivar na leitura. Um dia D foi alterado se existe lançamento com `dataLancamento <= D < dataRegistro`. O extrato guarda `dataRegistro`, no fuso da empresa, e `retroativo`.

**Justificativa**: cobre também os dias sem movimento, que não têm documento próprio, e dispensa marcações redundantes.

## D5. Cache

**Decisão**: Redis com TTL único de 10 s, chave formada por empresa e parâmetros normalizados. Se o Redis falhar, consultar o MongoDB.

**Desativação**: `CACHE_HABILITADO=false` na `reports-api` dispensa o Redis; toda consulta vai ao MongoDB e o limite de tempo passa a 500 ms (NFR-003). O padrão é ligado.

**Justificativa**: cabe com folga no prazo de 60 s (descoberta de até 1 s, ou menos com CDC, + consumo + heartbeat 15 s + cache 10 s) e dispensa invalidação entre serviços. O TTL de 1 h do PRD manteria saldos vencidos após reprocessar a DLQ.

## D6. Falhas de consumo

**Decisão**: separar dois casos. Falha **transitória** (MongoDB fora do ar): a mensagem volta à fila com espera crescente, sem limite de tentativas. Falha **permanente** (payload inválido): 5 tentativas e DLQ, com alerta e reprocessamento por script.

**Justificativa**: com limite único, uma parada de 30 minutos mandaria tudo para a DLQ e quebraria SC-001 e SC-002. O relay também não desiste: mantém `PENDING` com `next_attempt_at`.

## D7. Idempotência no registro

**Decisão**: `UNIQUE (empresa_id, chave_idempotencia)` e `hash_requisicao`. Repetição igual devolve `200` com o original; hash diferente devolve `409`. A chave é verificada antes da data. Em envio simultâneo, a violação de unicidade leva à releitura do vencedor em nova transação. O estorno usa a mesma regra.

## D8. Download da exportação

**Decisão**: download autenticado pela `reports-api`, que valida perfil, empresa e prazo de 15 min e transmite o arquivo do armazenamento. Substitui a URL pré-assinada do PRD.

**Justificativa**: a URL pré-assinada funciona para qualquer pessoa que a receba, o que contraria FR-021. Um agendador apaga arquivos expirados.

**Atualização (spec 005)**: vale para o CSV. O PDF usa URL pré-assinada, a pedido do usuário, com os limites da decisão P4 em `specs/005-exportacao-pdf/research.md`.

**Processamento**: a própria `reports-api` executa os jobs, reservados de forma atômica com prazo de posse, para que outra instância retome um job interrompido.

## D9. Autenticação

**Decisão**: OIDC com Keycloak no ambiente local e Cognito como alvo. O token traz `empresa_id` e o papel `OPERADOR` ou `GERENTE`. O frontend usa Authorization Code com PKCE. A empresa vem sempre do token.

**Justificativa**: evita guardar senhas e atende ao cadastro prévio de usuários, importados com o realm.

## D10. Imutabilidade no banco

**Decisão**: trigger em `lancamento_caixa` que rejeita `DELETE` e qualquer `UPDATE` que não seja `LIQUIDADO` para `ESTORNADO`.

## D11. Versões

| Componente | Versão | Observação |
| :--- | :--- | :--- |
| Java | 25 | Versão LTS, suportada pelo Spring Boot 4.2.1; a mesma na compilação, nas imagens e no CI (era 21 até 2026-12-31) |
| Spring Boot | 4.2.1 | Suporte aberto até 2027-12-31 |
| springdoc-openapi | 3.3.1 | Construído sobre o Boot 4.2.0 |
| springdoc Maven plugin | 1.6 | |
| Testcontainers | 2.0.5, gerenciada pelo Boot | Não sobrescrever |
| AWS SDK | 2.61.10 | Cliente S3, também usado com o MinIO |
| React / Vite / TypeScript | 19.3.1 / 8.4.6 / 7.1.2 | Fixar no lockfile |
| Vitest / Playwright | 5.1.2 / 1.66.1 | |

**Alternativa**: Spring Boot 3.5.16, rejeitada pelo responsável porque o suporte aberto acabou em 2026-06-30.

## D12. Infraestrutura local

**Decisão**: Docker Compose com PostgreSQL, MongoDB em replica set de um nó, RabbitMQ, Redis, MinIO e Keycloak. Manifestos Kubernetes com Kustomize (`base` e `overlays/local`), validados em cluster local.

## D13. Proteção das chamadas REST: JWS e TLS

**Decisão**: tokens JWT assinados em JWS com RS256 e TLS 1.2 ou superior em toda chamada, até o serviço.

- As APIs obtêm as chaves públicas do IdP (JWKS), mantêm-nas em cache e verificam assinatura, algoritmo, emissor, audiência e validade.
- Só RS256 é aceito, o que bloqueia `alg: none` e troca de algoritmo. É também o algoritmo usado pelo Cognito.
- No ambiente local, o TLS usa certificado de desenvolvimento gerado por script e fora do Git.

**Justificativa**: o pedido original era usar JWS para criptografar, mas JWS só assina: o conteúdo segue legível. O TLS fornece a criptografia, e o JWS, a autoria e a integridade do token.

**Alternativas**: assinar também o corpo (exige gerir chaves no navegador); assinar e criptografar o corpo com JWE (maior custo e latência, sem ameaça identificada que o TLS não cubra).

## D14. JWE no registro de lançamento (segundo MVP)

**Situação**: adiado para o segundo MVP por decisão do usuário em 2026-12-31. O desenho abaixo continua válido.

**Decisão**: aceitar o corpo do `POST /v1/transactions` em JWE compacto (`RSA-OAEP-256` e `A256GCM`), com chave pública obtida em `GET /v1/encryption-keys`.

- **Ameaça coberta**: leitura do lançamento por intermediário que abre o TLS, como balanceador, WAF ou gateway.
- **Limites**: não protege respostas, consultas nem navegador comprometido, e não autentica quem envia; isso continua com o JWS do token.
- **Idempotência**: o hash é calculado sobre o conteúdo decifrado, porque cada envio gera um texto cifrado diferente.
- **Chaves**: par em Secret, compartilhado entre réplicas e identificado por `kid`. Na rotação, a chave anterior continua aceita por um período. Algoritmos fora da lista são recusados.
- **Modo**: `disabled` (padrão), `optional` ou `required`. O modo `optional` mantém o Swagger UI utilizável no ambiente local.
- **Bibliotecas**: Nimbus JOSE + JWT, já usada pelo Spring Security, e `jose` no frontend.

**Justificativa**: demonstra criptografia de mensagem onde o navegador só precisa da chave pública e sem criar dependência externa para o registro.

**Alternativas**: JWE em todos os endpoints (exige chave privada no navegador e afeta contratos, WAF e testes, com ganho pequeno sobre o TLS); não usar JWE (suficiente para o MVP e situação padrão se a etapa for cortada).

**Quando ampliar**: entrada de `conta` e `parceiro_negocio`, integração entre servidores ou exigência regulatória.

## D15. Exposição de dados financeiros

**Decisão**: não registrar corpo, valor ou descrição em log; enviar `Cache-Control: no-store` em respostas financeiras; manter TLS também entre o balanceador e o serviço.

**Justificativa**: reduz os vazamentos mais prováveis a um custo baixo.

## D16. Sessão sem uso (FR-029)

**Decisão**: o frontend mede o uso (clique, toque, teclado e rolagem) e encerra a sessão após 30 minutos, com aviso no minuto final. As abas trocam o horário do último uso por `BroadcastChannel`. No encerramento, os dados saem da memória e a sessão do provedor é terminada, para exigir a senha. O Keycloak usa o mesmo limite (`ssoSessionIdleTimeout`) para o caso de a aba ser fechada.

**Justificativa**: a renovação automática do token mantém a sessão do provedor viva enquanto a página está aberta, então o limite do provedor sozinho não atende ao requisito.

**Recarregar a página**: os tokens ficam só na memória e se perdem. Um indicador no `sessionStorage`, sem token nem dado do usuário, faz o frontend consultar o provedor com `prompt=none` e voltar à mesma tela. O indicador sai quando a sessão termina, por saída, falta de uso ou expiração; se a sessão do provedor acabou, aparece a tela de entrada, com aviso.

## D17. Situação não confirmada (FR-028)

**Decisão**: a pendência começa antes do envio e termina só com uma resposta conclusiva. Lançamento e chave ficam na memória, inclusive ao trocar de tela. O `sessionStorage` guarda apenas um indicador, sem dado do lançamento, usado para orientar a conferência depois de recarregar.

**Limite aceito**: após recarregar, a interface não sabe se o lançamento foi gravado; o usuário confere nos recentes.

**Estorno**: a pendência vale só enquanto o diálogo está aberto, com aviso ao sair da página e reenvio com a mesma chave. Não há indicador guardado, porque a lista mostra se o estorno ocorreu e o servidor recusa um segundo.

## D18. Telas (NFR-011 e NFR-012)

**Decisão**: um só desenho responsivo, com HTML nativo e sem biblioteca de componentes. O `axe-core`, no Playwright, verifica cada tela em 360 px e em 1280 px, e os fluxos principais têm teste só com o teclado.

**Limite aceito**: a verificação automática encontra apenas parte das falhas de acessibilidade; a revisão com leitor de tela continua manual.
