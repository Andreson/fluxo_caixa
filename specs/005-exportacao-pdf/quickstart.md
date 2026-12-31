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
4. Rode `infra/scripts/teste_link_pdf.py`, que confere o link sem login e o vencimento em até 3 minutos, sem esperar os 15. **Esperado:** `PASSOU`.
5. Peça o link como `operador.a` (o script do passo 4 já confere). **Esperado:** `403`.
6. Rode `infra/scripts/verificar-logs.sh`. **Esperado:** nenhum endereço assinado, valor ou descrição.
