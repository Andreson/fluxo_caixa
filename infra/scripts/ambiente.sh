# Funções comuns aos scripts de operação e teste. Uso: source ambiente.sh
# Descobre se as aplicações estão no cluster kind ou minikube (k8s-local.sh) ou no Compose (--profile apps).
infra="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

contexto=kind-fluxo-caixa
kubectl --context "$contexto" --request-timeout=5s -n fluxo-caixa get deployment core-api >/dev/null 2>&1 || contexto="${PERFIL_MINIKUBE:-minikube}"
k() { kubectl --context "$contexto" -n fluxo-caixa "$@"; }
dc() { docker compose -f "$infra/docker-compose.yml" --profile apps "$@"; }
falhar() { echo "FALHOU: $*" >&2; exit 1; }
sql() { dc exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres -d fluxo_caixa -Atc "$1"; }
mongo() { dc exec -T mongo sh -c 'mongosh --quiet -u root -p "$MONGO_INITDB_ROOT_PASSWORD" fluxo_caixa --authenticationDatabase admin --eval "$1"' sh "$1"; }

if k get deployment core-api >/dev/null 2>&1; then
  ambiente="cluster ($contexto)"
  seletor() { local IFS=,; echo "app.kubernetes.io/name in ($*)"; }
  parar() { k scale "${@/#/deployment/}" --replicas=0 >/dev/null
            k wait --for=delete pod -l "$(seletor "$@")" --timeout=90s >/dev/null; }
  religar() { k scale "${@/#/deployment/}" --replicas=1 >/dev/null; }
  no_ar() { k get pods --no-headers -l "$(seletor "$@")" 2>/dev/null | grep -c . || true; }
  registros() { k logs -l "$(seletor "$1")" --tail=-1 --since="$2" --prefix=false; }
elif [ -n "$(dc ps -q core-api 2>/dev/null)" ]; then
  ambiente="Compose"
  parar() { dc stop "$@" >/dev/null 2>&1; }
  religar() { dc start "$@" >/dev/null 2>&1; }
  no_ar() { local s n=0; for s in "$@"; do [ -z "$(dc ps -q --status running "$s")" ] || n=$((n + 1)); done; echo "$n"; }
  registros() { dc logs --no-log-prefix --since "$2" "$1"; }
else
  falhar "as aplicações não estão no ar: use k8s-local.sh ou o Compose com --profile apps"
fi
