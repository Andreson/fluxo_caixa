#!/usr/bin/env bash
# Sobe as aplicações em um cluster nesta máquina, com os bancos, a mensageria e o Keycloak do Compose.
# Uso: [CLUSTER=kind|minikube] [VERSAO=commit] k8s-local.sh [subir|remover]
#   Sem VERSAO, usa as imagens do Compose (docker compose --profile apps build).
#   Com VERSAO, usa as imagens que o GitHub Actions publicou para o commit e, se a nova versão
#   não ficar pronta, volta à anterior. É o modo do deploy (infra/deploy/README.md).
#   CLUSTER=minikube usa um cluster que já existe, com driver docker (perfil em PERFIL_MINIKUBE;
#   padrão: minikube). Nunca cria nem apaga esse cluster.
# Abre em https://localhost:5173, a mesma porta do Compose e do Vite: pare um antes de usar o outro.
set -euo pipefail
infra="$(cd "$(dirname "$0")/.." && pwd)"
apps=(core-api producer-outbox-relay consumer-consolidation-data reports-api frontend)
registro=ghcr.io/andreson/fluxo_caixa
CLUSTER="${CLUSTER:-kind}" VERSAO="${VERSAO:-}" perfil="${PERFIL_MINIKUBE:-minikube}"

# Contexto explícito: nunca aplica em outro cluster configurado na máquina.
case "$CLUSTER" in
  kind) contexto=kind-fluxo-caixa ;;
  minikube) contexto="$perfil" ;;
  *) echo "CLUSTER deve ser kind ou minikube" >&2; exit 2 ;;
esac
k() { kubectl --context "$contexto" "$@"; }
mk() { minikube -p "$perfil" "$@"; }
falhar() { echo "FALHOU: $*" >&2; exit 1; }
[[ -z "$VERSAO" || "$VERSAO" =~ ^[0-9a-f]{40}$ ]] || falhar "VERSAO deve ser o commit completo, com 40 caracteres"
[[ -z "$VERSAO" || "$CLUSTER" = minikube ]] || falhar "VERSAO só vale com CLUSTER=minikube"

case "${1:-subir}" in
  remover)
    [ "$CLUSTER" = kind ] && exec kind delete cluster --name fluxo-caixa
    docker rm -f fluxo-caixa-borda >/dev/null 2>&1 || true
    exec kubectl --context "$contexto" delete namespace fluxo-caixa traefik ;;
  subir) ;;
  *) echo "Uso: $0 [subir|remover]" >&2; exit 2 ;;
esac

if [ "$CLUSTER" = minikube ]; then
  # Conferido antes, porque "minikube start" criaria um cluster se o perfil não existisse.
  docker info >/dev/null 2>&1 || falhar "o Docker não está no ar"
  memoria="$(docker container inspect "$perfil" --format '{{.HostConfig.Memory}}' 2>/dev/null)" ||
    falhar "não há um minikube com driver docker no perfil \"$perfil\"; este script não cria um"
  # Zero é sem limite. Com menos de 3 GB, as aplicações não cabem durante a troca de versão.
  [ "$memoria" = 0 ] || [ "$memoria" -ge 3000000000 ] ||
    falhar "o cluster tem $((memoria / 1048576)) MB de memória; aumente para 4 GB (infra/deploy/README.md)"
  if ! mk status >/dev/null 2>&1; then mk start --keep-context; fi
fi
docker compose -f "$infra/docker-compose.yml" up -d --wait
if [ "$CLUSTER" = kind ]; then
  kind get clusters 2>/dev/null | grep -qx fluxo-caixa ||
    kind create cluster --config "$infra/k8s/overlays/local/kind.yaml" --wait 90s
elif ! docker port "$perfil" 443/tcp 2>/dev/null | grep -x '127.0.0.1:5173' >/dev/null; then
  # A porta do minikube só pode ser publicada na criação; este contêiner faz a ligação com o nó.
  docker rm -f fluxo-caixa-borda >/dev/null 2>&1 || true
  docker run -d --name fluxo-caixa-borda --restart unless-stopped --network "$perfil" \
    --read-only --cap-drop ALL --security-opt no-new-privileges --user 65532:65532 \
    -p 127.0.0.1:5173:5173 alpine/socat:1.8.0.3 TCP-LISTEN:5173,fork,reuseaddr "TCP:$perfil:443" >/dev/null
fi

if [ -n "$VERSAO" ]; then
  overlay=homologacao
  # Antes de mudar o cluster: se faltar uma imagem, a versão atual continua no ar.
  for app in "${apps[@]}"; do
    imagem="$registro/$app:$VERSAO"
    mk image ls | grep -xF "$imagem" >/dev/null && continue
    echo "Baixando $app"
    mk image pull "$imagem" >/dev/null 2>&1 || true
    mk image ls | grep -xF "$imagem" >/dev/null || falhar "imagem não encontrada: $imagem (o fluxo do GitHub terminou? a imagem é pública?)"
  done
else
  overlay=local
  for app in "${apps[@]}"; do docker tag "fluxo-caixa/$app:latest" "fluxo-caixa/$app:local"; done
  locais=($(printf 'fluxo-caixa/%s:local ' "${apps[@]}"))
  if [ "$CLUSTER" = kind ]; then kind load docker-image --name fluxo-caixa "${locais[@]}"
  else mk image load "${locais[@]}"; fi
fi

set -a; . "$infra/.env"; set +a
k apply -f "$infra/k8s/base/namespace.yaml"
k create namespace traefik --dry-run=client -o yaml | k apply -f -
aplicar() { k "$@" --dry-run=client -o yaml | k apply -f - ; }
# As senhas vão pela entrada padrão, e não na linha de comando, que outros processos podem ler.
segredo() { aplicar create secret generic "$1" -n fluxo-caixa --from-env-file=/dev/stdin; }

segredo core-api <<FIM
CORE_API_DB_PASSWORD=$CORE_API_DB_PASSWORD
CORE_MIGRACAO_PASSWORD=$CORE_MIGRACAO_PASSWORD
IDP_GESTAO_SEGREDO=$IDP_GESTAO_SEGREDO
FIM
segredo producer-outbox-relay <<FIM
OUTBOX_RELAY_DB_PASSWORD=$OUTBOX_RELAY_DB_PASSWORD
OUTBOX_CDC_DB_PASSWORD=$OUTBOX_CDC_DB_PASSWORD
OUTBOX_RELAY_RABBITMQ_PASSWORD=$OUTBOX_RELAY_RABBITMQ_PASSWORD
FIM
segredo consumer-consolidation-data <<FIM
CONSOLIDATION_MONGO_URI=mongodb://consolidation:$CONSOLIDATION_MONGO_PASSWORD@mongo:27017/fluxo_caixa?replicaSet=rs0&serverSelectionTimeoutMS=3000&connectTimeoutMS=3000&socketTimeoutMS=10000
CONSOLIDATION_RABBITMQ_PASSWORD=$CONSOLIDATION_RABBITMQ_PASSWORD
FIM
segredo reports-api <<FIM
REPORTS_MONGO_URI=mongodb://reports:$REPORTS_MONGO_PASSWORD@mongo:27017/fluxo_caixa?replicaSet=rs0&serverSelectionTimeoutMS=2000&connectTimeoutMS=2000&socketTimeoutMS=5000
REDIS_PASSWORD=$REDIS_PASSWORD
APP_ARMAZENAMENTO_SENHA=$MINIO_ROOT_PASSWORD
FIM
for nome in core-api-tls reports-api-tls frontend-tls borda-tls; do
  aplicar create secret tls "$nome" -n fluxo-caixa --cert="$infra/certs/servidor.crt" --key="$infra/certs/servidor.key"
done
aplicar create configmap idp-ca -n fluxo-caixa --from-file=ca.crt="$infra/certs/ca.crt"
aplicar create configmap ca-interna -n traefik --from-file=ca.crt="$infra/certs/ca.crt"

revisao() { k -n fluxo-caixa get deployment "$1" --ignore-not-found \
  -o 'jsonpath={.metadata.annotations.deployment\.kubernetes\.io/revision}'; }
anteriores=(); for app in "${apps[@]}"; do anteriores+=("$(revisao "$app")"); done

kubectl kustomize "$infra/k8s/overlays/$overlay" | sed "s/:VERSAO\$/:$VERSAO/" | k apply -f -

esperar() {
  k -n traefik rollout status deployment/traefik --timeout=120s || return 1
  local app
  for app in "${apps[@]}"; do k -n fluxo-caixa rollout status "deployment/$app" --timeout="${ESPERA:-240s}" || return 1; done
}
# Pela borda, como o navegador: a tela abre e as duas APIs respondem que falta o token.
conferir() {
  local item codigo
  for item in /=200 /api/core/v1/categories=401 /api/reports/v1/reports/daily-balance=401; do
    codigo="$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 --retry 10 --retry-delay 2 --retry-all-errors \
      --cacert "$infra/certs/ca.crt" "https://localhost:5173${item%=*}")" || true
    [ "$codigo" = "${item#*=}" ] || { echo "${item%=*} respondeu $codigo; esperado ${item#*=}" >&2; return 1; }
  done
}
if ! { esperar && conferir; }; then
  k -n fluxo-caixa get pods >&2
  [ -n "$VERSAO" ] || falhar "as aplicações não ficaram prontas"
  # As migrations não voltam: elas só acrescentam, e a versão anterior continua compatível.
  for i in "${!apps[@]}"; do
    app="${apps[$i]}" antes="${anteriores[$i]}"
    [ -z "$antes" ] || [ "$(revisao "$app")" = "$antes" ] ||
      k -n fluxo-caixa rollout undo "deployment/$app" --to-revision="$antes" >&2
  done
  [ -n "${anteriores[0]}" ] || falhar "primeira versão neste cluster não ficou pronta; não há anterior"
  esperar && conferir || falhar "a versão $VERSAO e a volta à anterior falharam"
  falhar "a versão $VERSAO não ficou pronta; a anterior voltou"
fi
echo "Pronto: https://localhost:5173${VERSAO:+ (versão $VERSAO)}"
