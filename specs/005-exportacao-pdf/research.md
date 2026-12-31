# Research: Exportação do Extrato em PDF

## P1. Biblioteca

**Decisão**: OpenPDF 4.0.1, com as fontes Liberation embutidas no arquivo.

**Justificativa**: é mantida, tem licença LGPL/MPL, grava enquanto lê e já traz tabela com cabeçalho repetido. A fonte embutida garante acentos em qualquer leitor e texto pesquisável.

**Alternativas**: iText 7 exige licença AGPL ou comercial. PDFBox não tem tabelas. Converter HTML exige carregar o documento inteiro na memória.

**Limite**: um símbolo ausente da fonte, como um emoji, sai como `?`. A biblioteca o omitiria em silêncio, o que a FR-005 não permite.

## P2. Mesmos dados do CSV

**Decisão**: os dois formatos usam a mesma leitura por cursor, `percorrerExtrato`. Os totais do PDF são somados das próprias linhas escritas e preenchidos no topo ao final.

**Justificativa**: totais vindos de outra consulta poderiam divergir das linhas se um lançamento chegasse durante a geração. O "atualizado até" é lido antes das linhas; por isso nunca promete mais do que o arquivo traz.

## P3. Nome da empresa

**Decisão**: campo opcional `razaoSocial` no `ConsolidationHeartbeat`, gravado em `controle_consolidacao`.

**Justificativa**: o lado de leitura não conhece o nome e não pode consultar o PostgreSQL. O heartbeat sai a cada 15 s por empresa, então uma mudança de nome se propaga sozinha. O relay ganha permissão de leitura só dessa coluna.

**Alternativas**: o token não traz o nome. No evento de lançamento, o nome se repetiria em cada mensagem e faltaria para quem ainda não lançou nada.

Sem heartbeat recebido, o PDF mostra "não informada".

## P4. Link temporário

**Decisão**: `POST /v1/reports/export/{jobId}/download-link` valida perfil e empresa, registra a auditoria e devolve uma URL pré-assinada com duração igual ao que falta para `expiraEm`. Pedir de novo gera outra URL com o mesmo vencimento.

**Justificativa**: `POST` porque cada obtenção é registrada e a resposta não pode ficar em cache. A URL não é gravada no banco nem em log.

**Separação**: o PDF não sai pelo download com login, e o CSV não tem link. Os dois casos respondem `404`.

**Credencial**: a assinatura vence junto com a credencial. O SDK renova a do ECS quando faltam 15 minutos, prazo máximo do link.

**AWS**: a política do bucket recusa assinaturas com mais de 15 minutos, mesmo se o código errar a duração.

## P5. Endereço público no ambiente local

**Decisão**: o caminho `/fluxo-caixa-exportacoes/` da própria aplicação (`https://localhost:5173`) leva ao MinIO. O endereço assinado é esse, e o servidor intermediário preserva o cabeçalho `Host`, que faz parte da assinatura.

**Justificativa**: o navegador usa TLS e o certificado já aceito, sem certificado novo no MinIO, sem CORS e sem abrir a política de segurança da página. Vale para o Compose, o Vite e o cluster local. Só leitura é aceita nesse caminho.

**Alternativa**: TLS no próprio MinIO exigiria recriar os certificados de quem já usa o ambiente.

## P6. Download no navegador

**Decisão**: o botão pede o link e o abre em nova aba, sem informar a origem. O arquivo vem como anexo.

**Justificativa**: se o prazo vencer nesse instante, o erro do armazenamento aparece na outra aba e a aplicação continua aberta.

## P7. Jobs antigos

**Decisão**: job sem `formato` é CSV, com a mesma chave `.csv` de antes.

**Justificativa**: evita migração e permite implantar com jobs na fila.
