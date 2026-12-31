# Validação da exportação em PDF

Roteiro do [quickstart](../specs/005-exportacao-pdf/quickstart.md), executado em 2026-12-31 no Compose local e, para o vencimento do link, também na homologação da AWS.

## Quickstart local

| # | Cenário | Resultado |
| :---: | :--- | :--- |
| 1 | Gerar o PDF de 31 dias | Concluído, com 854 lançamentos em páginas numeradas |
| 2 | Vencimento e aviso na tela | Exibidos; o download não pede novo login |
| 3 | Comparar com o CSV | Mesmos 854 valores; diferença de R$ 0,00 |
| 4 | Vencimento do link | Abre sem login no prazo; `403` depois dele e sem assinatura |
| 5 | Link pedido por Operador e por outra empresa | `403` e `404` |
| 6 | `verificar-logs.sh` | Nenhum link, valor ou descrição, depois da correção abaixo |

## Vencimento do link

| Ambiente | Como | Resultado |
| :--- | :--- | :--- |
| Homologação (S3) | Um link real, acompanhado por 15 min | `200` a 20 s do fim; `403` 5 s depois dele |
| Local (MinIO) | Um link real, acompanhado por 15 min | `200` a 15 s do fim; `403` 5 s depois dele, e `410` ao pedir outro |
| Local (MinIO) | `infra/scripts/teste_link_pdf.py` | 12 de 12 verificações em 24 s |

Na homologação, a credencial temporária que assina o link durou todo o prazo nesse teste (research, P4).

O script não espera 15 minutos: assina o mesmo endereço com os mesmos 900 s, mas com início no passado. O prazo do sistema não muda.

## Tempo de geração (SC-002)

20 gerações seguidas de 5.000 lançamentos, com MongoDB e MinIO em contêineres: mediana de 134 ms, 95% em até 167 ms e a pior em 242 ms. A meta é 60 s. O tempo na fila, de até 2 s, não está incluído.

## Falha encontrada e corrigida

O log de erros do nginx local gravava o endereço assinado quando o PDF era grande ou o acesso era recusado, contra a FR-019. O log de acesso já o omitia. A correção está em `infra/nginx/apis.conf`, e `verificar-logs.sh` passou a provocar uma recusa para detectar o problema. A homologação não usa esse caminho: o navegador fala direto com o S3.

## Testes de tela

15 de 15 em `exportacao.spec.ts` e `acessibilidade.spec.ts`, com WCAG 2.2 AA em 360 e 1280 px.

## Não verificado

- Cluster local: só os testes dos manifestos.
- Leitura e impressão do PDF por um contador (história 3).
