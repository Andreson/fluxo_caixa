# Research: Gestão de Usuários pelo Gerente

O comportamento do Keycloak foi conferido no código-fonte da versão 26.8.4. As dúvidas marcadas no plano foram confirmadas por `KeycloakUsuariosIT`.

## U1. Fonte dos usuários

**Decisão**: o provedor de identidade é a única fonte. O PostgreSQL não guarda cópia de nome, e-mail, perfil nem situação.

**Justificativa**: duas cópias divergem quando uma gravação falha, e o login só obedece ao provedor.

**Alternativas**: tabela de usuários na `core-api`. Facilita listar e contar, mas exige sincronizar e duplica dados pessoais.

## U2. Keycloak agora, Cognito depois

**Decisão**: interface `ProvedorUsuarios`, com implementação para o Keycloak. As garantias ficam em um conjunto de testes que uma implementação futura também deverá passar.

**Justificativa**: o Keycloak é o provedor do ambiente local e da homologação. O Cognito é o alvo de produção, mas as APIs ainda não aceitam os tokens dele, que não trazem `aud`.

**Diferenças a tratar no Cognito**: `ListUsers` não filtra por atributo personalizado, então a lista por empresa precisará de outro meio, como um grupo por empresa. A validade da senha provisória precisa mudar de 7 para 3 dias, e a do token, de 15 para 5 minutos.

## U3. Credencial e isolamento por empresa

**Decisão**: cliente de serviço `fluxo-caixa-gestao`, com `client_credentials` e só os papéis de consulta e gestão de usuários do próprio realm. Antes de cada operação, a `core-api` lê o usuário alvo e exige que o `empresa_id` seja o do token. Alvo de outra empresa responde `404`, igual a um inexistente.

A `core-api` também consulta o autor no provedor e exige que esteja ativo, seja Gerente e pertença à mesma empresa. Assim, um Gerente recém-desabilitado não usa os minutos restantes do acesso para criar outra conta.

**Justificativa**: o Keycloak não restringe essa permissão por atributo.

**Alternativas**: usar o `admin` do Keycloak dá poder sobre tudo. Repassar o token do Gerente exigiria papéis administrativos no token do navegador.

O cliente também precisa do escopo `kc-admin-api`, sem o qual o token dele não é aceito pela API administrativa.

**Certificado**: `IDP_ADMIN_SSL_BUNDLE` indica a CA do endereço administrativo. No ECS de homologação ele é interno e usa a CA dos contêineres, diferente da do endereço público.

## U4. Bloqueio em até 5 minutos

**Decisão**: `accessTokenLifespan` de **240 segundos**. Ao desabilitar, o usuário recebe `enabled: false` e tem as sessões encerradas.

**Justificativa**: o Keycloak recusa a renovação de um usuário desabilitado. A validação das APIs aceita o token por mais 60 segundos após o vencimento, para tolerar diferença de relógio. Com 240 + 60, o limite é de 5 minutos; com 300, seria de 6. O frontend já renova o token sozinho.

**Sessão offline**: o escopo `offline_access` saiu dos clientes, porque essa sessão sobreviveria ao encerramento.

**Consequência**: com o provedor fora do ar, o uso continua só até o token vencer.

**Alternativas**: consultar o provedor a cada chamada tornaria o registro dependente dele. Uma lista de bloqueados teria de ser lida também pela `reports-api`, o que cruza a fronteira entre os serviços.

## U5. Perfil por grupo

**Decisão**: criar os grupos `OPERADOR` e `GERENTE`, cada um com o papel de mesmo nome. O cadastro informa o grupo.

**Justificativa**: o Keycloak ignora papéis no pedido de criação, mas aceita grupo, atributos e senha juntos. Uma só chamada evita usuário sem perfil ou sem empresa. O token não muda, porque os papéis herdados do grupo entram na claim `roles`.

**Migração**: os usuários atuais têm o papel direto. `atualizar-realm.sh` os coloca no grupo e remove o papel direto. Pode ser executado mais de uma vez.

## U6. Repetição e falha parcial

**Decisão**: nome de usuário e e-mail únicos impedem duplicar. Se a resposta do cadastro se perder, a tela orienta a conferir a lista e gerar outra senha provisória.

**Justificativa**: guardar a senha para repetir a resposta criaria o risco que a FR-006 evita. Uma senha gerada e nunca exibida não é conhecida por ninguém.

Na redefinição, a resposta só traz a senha se o encerramento das sessões der certo. Caso contrário, responde `503` e o Gerente repete.

A auditoria grava o pedido **antes** de chamar o provedor e o resultado depois. Nenhuma mudança acontece sem registro, mesmo que o banco caia no meio.

## U7. Isolamento do registro de lançamentos

**Decisão**: limite de 2 s para conectar e para responder, e no máximo duas operações de gestão simultâneas por instância; a terceira recebe `503`. O cadastro não retém conexão do banco durante a chamada ao provedor. Só a U8 e a nova senha retêm, dentro desse limite.

**Justificativa**: o pool tem 10 conexões. Sem o limite, um provedor lento poderia ocupar todas e parar os lançamentos.

## U8. Nunca ficar sem Gerente ativo

**Decisão**: desabilitar usa uma transação com `pg_advisory_xact_lock` por empresa. Dentro dela, confere no provedor se existe outro Gerente ativo e só então desabilita. Desabilitar a si mesmo é recusado antes disso.

**Justificativa**: o provedor não oferece transação. O bloqueio põe em fila os pedidos da mesma empresa, mesmo entre instâncias.

**Limite**: mudanças feitas direto no console do Keycloak não passam por essa regra.

## U9. Senha provisória

**Decisão**: 16 caracteres sorteados com `SecureRandom`, sem símbolos fáceis de confundir. É gravada como temporária, o que obriga a troca no login. A tela a mostra uma vez e a esquece ao fechar.

**Validade de 72 horas**: o Keycloak não vence senha temporária. Uma rotina, a cada 5 minutos, procura as que vencem nos próximos 5 minutos. Se o usuário ainda não trocou a senha, ela é substituída por outra, aleatória e desconhecida. As instâncias dividem o trabalho com `SKIP LOCKED`.

**Política de senha do realm**: mínimo de 12 caracteres, diferente do nome de usuário e da senha anterior. Hoje não há política, e um usuário novo poderia escolher `1`.

## U10. Aviso de senha redefinida

**Decisão**: `senha_provisoria` guarda quem redefiniu e quando. Após o login, o frontend consulta `GET /v1/me/password-notice` e mostra o aviso até o usuário confirmar. O usuário é identificado pelo `sub` do token.

**Justificativa**: o login acontece no Keycloak; a primeira tela sob nosso controle é a do sistema. Se a consulta falhar, o uso segue normalmente e o aviso aparece no próximo acesso.

Confirmar o aviso não muda a situação da senha: `USADA` é marcada só pela rotina de vencimento.

O primeiro cadastro não gera aviso: ele vale para redefinições.
