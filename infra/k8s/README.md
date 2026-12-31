# Kubernetes

| Pasta | Conteúdo |
| :--- | :--- |
| `base/` | Os cinco workloads, Ingress e regras de rede, sem endereços nem segredos |
| `overlays/local/` | Cluster kind com Traefik; bancos, RabbitMQ e Keycloak continuam no Compose |
| `overlays/homologacao/` | O `local` com as imagens publicadas pelo GitHub Actions; usado no deploy em um minikube que já existe ([passo a passo](../deploy/README.md)) |
| `overlays/aws/` | Modelo para o EKS com ALB e WAF. **Ainda não foi testado em uma conta AWS** |

## Cluster local

Exige `kind` e `kubectl`. Usa a porta 5173, a mesma do Compose com `--profile apps` e do Vite: use um de cada vez.

```bash
docker compose -f infra/docker-compose.yml --profile apps build   # ao mudar o código
infra/scripts/k8s-local.sh                                        # abre em https://localhost:5173
infra/scripts/k8s-local.sh remover                                # apaga só o cluster; os dados ficam no Compose
python3 infra/scripts/test_k8s.py                                 # testa os manifestos, sem cluster
```

Depois de reconstruir uma imagem com o cluster no ar, reinicie o serviço:
`kubectl --context kind-fluxo-caixa -n fluxo-caixa rollout restart deployment/core-api`.

Para desligar o cache dos relatórios: `kubectl --context kind-fluxo-caixa -n fluxo-caixa set env deployment/reports-api CACHE_HABILITADO=false`.

No cluster local há uma réplica por serviço (duas do relay) e não há HPA, que depende do servidor de métricas.

## Antes de usar na AWS

- Troque todos os valores `SUBSTITUIR` em `overlays/aws/kustomization.yaml` e crie os Secrets de `base/segredos.exemplo.yaml`.
- Aplique `infra/jwe`: ele cria os certificados `*-tls`. O ConfigMap `idp-ca` recebe a CA do provedor de identidade.
- A imagem do frontend recebe o endereço do provedor de identidade na construção (`VITE_OIDC_AUTHORITY`).
- O cluster precisa do AWS Load Balancer Controller, do servidor de métricas e de um plugin de rede que aplique `NetworkPolicy`.
- O limite de requisições é uma regra da ACL do WAF, que não é criada aqui.
- O relay escala por CPU. O PRD prevê escalar pelos eventos pendentes, com KEDA; isso depende de um servidor de métricas da aplicação.
- Em `OUTBOX_TYPE=CDC`, reserve no PostgreSQL um slot e um `wal_sender` por réplica do relay, em dobro.
