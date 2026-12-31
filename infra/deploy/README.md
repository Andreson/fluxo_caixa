# Deploy pelo GitHub Actions

O ambiente de homologação é um minikube que já roda em outro Mac e faz o papel do cluster da AWS. O deploy só usa esse cluster: não cria nem apaga nenhum. Se ele estiver parado, é religado.

```
envio para a main ─> CI (repositório público) testa e publica as imagens no GHCR, com o commit como etiqueta
botão "Run workflow" ─> Deploy (repositório privado) ─> runner no outro Mac ─> minikube
```

- **O GitHub não acessa o Mac.** O runner instalado nele busca o trabalho: não há porta aberta, IP fixo nem `kubeconfig` no GitHub.
- **O deploy fica em um repositório privado.** Um runner ligado a um repositório público executaria código de pull requests de terceiros.
- **Senhas e certificados nascem no Mac de destino**, em `~/fluxo_caixa_homologacao/infra`, e não saem dele. Não apague essa pasta: os bancos usam essas senhas.
- **Se a nova versão falhar, a anterior volta sozinha.** Se faltar uma imagem, nada muda no cluster. As migrations não voltam; por isso, cada uma precisa ser compatível com a versão anterior.

## 1. Preparar o Mac de destino

**Programas:** Docker (Docker Desktop ou Colima) com o Compose, `minikube`, `kubectl` e `git`. Confira:

```bash
docker compose version
kubectl version --client
minikube profile list                                              # driver "docker"
kubectl --context minikube get nodes                               # "Ready"
minikube ssh -- getent hosts host.docker.internal                  # um endereço: é por ele que o cluster chega aos bancos
docker inspect minikube --format '{{.HostConfig.Memory}}'          # 4294967296 (4 GB) ou 0 (sem limite)
minikube addons list | grep -w ingress                             # "disabled"
lsof -nP -iTCP -sTCP:LISTEN | grep -E ':(5173|5432|5672|6379|9000|9001|9443|15672|27017) '   # nada
```

- **Driver:** precisa ser `docker`. Com outro, o deploy para antes de mudar qualquer coisa.
- **Perfil:** se não se chamar `minikube`, crie a variável `PERFIL_MINIKUBE` com o nome no repositório de deploy, em *Settings → Secrets and variables → Actions → Variables*.
- **Addon `ingress`:** se estiver ativo, desative com `minikube addons disable ingress`; ele ocupa a porta 443 do cluster.
- **Porta 5173:** o deploy a liga ao cluster com um contêiner pequeno, `fluxo-caixa-borda`. Não é preciso `minikube tunnel`.
- **Regras de rede (`NetworkPolicy`):** só valem se o plugin de rede do cluster as aplicar, como o Calico. Sem isso, o sistema funciona, mas sem esse isolamento interno.

**Memória:** 6 GB para o Docker e 4 GB para o cluster. Para aumentar sem recriar o cluster:

```bash
minikube stop
colima stop && colima start --cpu 4 --memory 6      # no Docker Desktop: Settings → Resources
docker update --memory 4g --memory-swap 4g minikube
minikube start
```

**Compose no Colima**, que não o instala:

```bash
brew install docker-compose
mkdir -p ~/.docker/cli-plugins
ln -sfn "$(brew --prefix)/opt/docker-compose/bin/docker-compose" ~/.docker/cli-plugins/docker-compose
```

**Sempre no ar:** o runner e o Docker dependem do usuário conectado e do Mac sem dormir. Inicie o Docker com a sessão: `brew services start colima` ou, no Docker Desktop, *Settings → General → Start Docker Desktop when you sign in*.

## 2. Criar o repositório privado

Crie `fluxo_caixa_deploy` como **privado** e copie `deploy.yml` desta pasta para `.github/workflows/deploy.yml` nele.

## 3. Instalar o runner

No repositório privado, abra *Settings → Actions → Runners → New self-hosted runner*, escolha **macOS** e **ARM64** e, no Mac de destino, execute os comandos de download da página. Depois:

```bash
./config.sh --url https://github.com/SUA_CONTA/fluxo_caixa_deploy --token TOKEN_DA_PAGINA --labels minikube
./svc.sh install && ./svc.sh start
```

O token vale por 1 hora e não deve ser compartilhado. O runner aparece como *Idle* na mesma página. Instale os programas da etapa 1 antes dele: o `config.sh` guarda o `PATH` do momento. Se instalar algum depois, repita `./svc.sh stop`, `./env.sh` e `./svc.sh start`.

## 4. Liberar as imagens

Depois da primeira execução do CI na `main`, abra cada um dos cinco pacotes no GitHub e confira se está público (*Package settings → Change visibility*). Assim o cluster os baixa sem senha.

## 5. Implantar

No repositório privado: *Actions → Deploy → Run workflow*. Deixe a versão vazia para usar o último commit da `main` ou informe um commit anterior para voltar a ele. No fim, o sistema abre em `https://localhost:5173` **no Mac de destino**.

A primeira execução demora mais, porque baixa os bancos e o Keycloak. Os usuários estão em `infra/keycloak/README.md`.

## Sem o GitHub

No Mac de destino, na pasta do projeto:

```bash
CLUSTER=minikube VERSAO=$(git rev-parse HEAD) infra/scripts/k8s-local.sh
CLUSTER=minikube infra/scripts/k8s-local.sh remover   # retira as aplicações; o cluster e os dados ficam
```
