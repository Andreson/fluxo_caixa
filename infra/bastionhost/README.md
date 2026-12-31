# Ponte para os bancos da homologação

Máquina pequena na rede privada, para acessar o PostgreSQL e o MongoDB de [`../ecs/conteineres`](../ecs/conteineres/README.md) pela sua máquina, por exemplo no DataGrip.

- **Sem exposição:** não tem IP público, chave SSH nem porta de entrada. O túnel passa pelo AWS Session Manager.
- **Alcance:** só o PostgreSQL e o MongoDB. O Terraform libera a entrada nos dois bancos apenas para esta máquina.
- **Só para homologação.** Não use em produção.

## Criar

1. **Permissão:** no console da AWS, em *IAM → Policies → Create policy → JSON*, cole [`politica-usuario.json`](politica-usuario.json) e anexe a política ao seu usuário. Ela completa as permissões de `infra/ecs`: libera o perfil desta máquina e o túnel, só nela.
2. **Máquina:** precisa de `infra/ecs/conteineres/plataforma.json`, já gerado para aquele módulo.

```bash
terraform -chdir=infra/bastionhost init
terraform -chdir=infra/bastionhost plan -out bastion.tfplan
terraform -chdir=infra/bastionhost apply bastion.tfplan
```

O state fica só na sua máquina: guarde-o. Este módulo não tem workflow no GitHub Actions.

## Conectar

Instale uma vez o plugin: `brew install --cask session-manager-plugin`.

1. **Abra os túneis**, um em cada terminal, com os comandos de `terraform -chdir=infra/bastionhost output tuneis`. Eles fecham sozinhos depois de um tempo sem uso.
2. **Copie a senha** sem mostrá-la na tela. Para o MongoDB, use `mongo` e `MONGO_INITDB_ROOT_PASSWORD`:

   ```bash
   aws secretsmanager get-secret-value --region us-east-2 --secret-id fluxo-caixa/conteineres/postgres \
     --query SecretString --output text | jq -r .POSTGRES_PASSWORD | pbcopy
   ```

3. **Gere o certificado** da CA, uma vez:

   ```bash
   grep '^SERVICOS_CA_B64=' infra/ecs/ambiente.env | cut -d= -f2- | base64 -d > ~/fluxo-caixa-ca.pem
   ```

4. **Preencha no DataGrip:**

   | Campo | PostgreSQL | MongoDB |
   | :--- | :--- | :--- |
   | Host e porta | `localhost`, `15432` | `localhost`, `27018` |
   | Usuário | `postgres` | `root` |
   | Banco | `fluxo_caixa` | `fluxo_caixa` |
   | Aba *SSH/SSL* | CA `~/fluxo-caixa-ca.pem`, modo *Verify CA* | CA `~/fluxo-caixa-ca.pem` |
   | URL | — | `mongodb://localhost:27018/fluxo_caixa?authSource=admin&tls=true&directConnection=true` |

> **Marque a conexão como *Read-only*.** Esses usuários podem alterar e apagar tudo, e mudar um lançamento direto no banco quebra o histórico e os relatórios.

## Desligar e remover

Desligada, a máquina cobra só o disco.

```bash
ID=$(terraform -chdir=infra/bastionhost output -raw instancia)
aws ec2 stop-instances --region us-east-2 --instance-ids "$ID"     # e start-instances para ligar
terraform -chdir=infra/bastionhost destroy                         # remove a máquina e o acesso dela aos bancos
```

Remova este módulo antes de destruir `infra/ecs/conteineres`: os grupos de segurança dos bancos citam a ponte.
