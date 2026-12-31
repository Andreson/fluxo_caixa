# Quickstart: Exportação do Extrato em PDF

## Testes automatizados

```bash
mvn -f backend/pom.xml verify -pl reports-api,producer-outbox-relay,consumer-consolidation-data,core-api -am
npm --prefix frontend test
```

## Atualizar um ambiente local existente

Não é preciso recriar certificados nem volumes:

```bash
docker compose -f infra/docker-compose.yml --profile apps up -d --build --wait
```

## Conferir

1. Entre como `gerente.a`, consulte um período em **Relatórios**, escolha **PDF** e gere o arquivo.
2. **Esperado:** a tela mostra o horário de vencimento e o aviso sobre o link. **Baixar arquivo** entrega o arquivo sem novo login.
3. Gere o mesmo período em CSV e compare os totais. **Esperado:** diferença de R$ 0,00.
4. Copie o endereço do download e abra em uma janela anônima. **Esperado:** funciona dentro do prazo e responde `403` depois dele.
5. Repita o pedido de link como `operador.a`. **Esperado:** `403`.
6. Rode `infra/scripts/verificar-logs.sh`. **Esperado:** nenhum endereço assinado, valor ou descrição.
