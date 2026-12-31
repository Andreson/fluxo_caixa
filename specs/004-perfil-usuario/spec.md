# Feature Specification: Perfil do Usuário

**Feature Branch**: `004-perfil-usuario`

**Created**: 2026-12-31

**Status**: Draft

**Input**: User description: "Crie um menu de perfil, onde o usuário vai poder ver as configurações do usuário dele e as permissões que ele tem. Usuários gerentes podem editar essas informações; usuários operadores, não. Crie uma funcionalidade de upload de foto, com a sugestão de alguns avatares simples. Crie 5 opções de avatares e deixe uma delas como default. O armazenamento dessas fotos será feito em um bucket S3; use URLs pré-assinadas para fazer o upload da foto. O nome do bucket vai ser imagen_profile. As configurações de criação de bucket, usar scripts Terraform."

## Overview

**Problema:** o usuário não tem onde conferir com quais dados e permissões está usando o sistema. Para saber se pode estornar ou ver relatórios, precisa tentar ou perguntar.

**Objetivo:** oferecer um menu de perfil com os dados e as permissões do usuário, edição para o Gerente e identificação visual por foto ou avatar.

**Usuários:** Operador e Gerente, os dois perfis já existentes.

**Termos:**

- **Perfil de acesso:** Operador ou Gerente. Define as permissões.
- **Dados do perfil:** nome, e-mail, nome de usuário, empresa e perfil de acesso.
- **Imagem do perfil:** a foto enviada ou o avatar escolhido.

## Clarifications

### Session 2026-12-31

- Q: Quem o Gerente pode editar? → A: O próprio perfil e o dos usuários da mesma empresa.
- Q: O que pode ser editado? → A: Só nome e e-mail; o perfil de acesso fica apenas para consulta.
- Q: Quem pode trocar a foto ou o avatar? → A: Todos, cada um somente a própria imagem.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Ver meus dados e permissões (Priority: P1)

Operador e Gerente abrem o menu de perfil e veem seus dados e o que podem ou não fazer no sistema, em linguagem comum.

**Why this priority**: é o pedido central, serve aos dois perfis e as demais histórias dependem desta tela.

**Independent Test**: entrar com um usuário de cada perfil e comparar os dados e as permissões exibidos com o que o sistema de fato permite.

**Acceptance Scenarios**:

1. **Given** um Operador autenticado, **When** abre o menu de perfil, **Then** vê seus dados e a lista de permissões, com lançamentos e categorias permitidos e estorno, relatórios e exportação não permitidos.
2. **Given** um Gerente autenticado, **When** abre o menu de perfil, **Then** vê seus dados e todas as permissões do seu perfil como permitidas.
3. **Given** um Operador na tela de perfil, **When** procura como alterar seus dados, **Then** encontra os campos apenas para leitura e a orientação de procurar um Gerente.
4. **Given** qualquer tela do sistema, **When** o usuário olha o cabeçalho, **Then** vê sua imagem de perfil e, por ela, abre o menu.

---

### User Story 2 - Editar dados do perfil (Priority: P2)

O Gerente corrige nome e e-mail, os próprios e os dos usuários da mesma empresa, sem depender do suporte.

**Why this priority**: completa o pedido, mas a consulta já entrega valor sem ela.

**Independent Test**: alterar um dado como Gerente, sair, entrar de novo e conferir o novo valor; repetir a tentativa como Operador e confirmar a recusa.

**Acceptance Scenarios**:

1. **Given** um Gerente na tela de perfil, **When** altera o nome e salva, **Then** recebe a confirmação e o novo nome aparece no perfil e no cabeçalho.
2. **Given** um Gerente editando, **When** informa um valor inválido, **Then** nada é salvo e a mensagem indica o campo e como corrigir.
3. **Given** um Operador, **When** tenta alterar dados do perfil por qualquer meio, inclusive fora da tela, **Then** o pedido é recusado e nada muda.
4. **Given** um Gerente de uma empresa, **When** tenta alterar um usuário de outra empresa, **Then** o pedido é recusado sem revelar se o usuário existe.
5. **Given** um Gerente, **When** altera o nome ou o e-mail de um Operador da mesma empresa, **Then** a mudança é salva e o Operador a vê no próprio perfil.
6. **Given** um Gerente, **When** tenta mudar o perfil de acesso, o nome de usuário ou a empresa de alguém por qualquer meio, **Then** o pedido é recusado e nada muda.

---

### User Story 3 - Escolher um avatar (Priority: P2)

O usuário se identifica no sistema com um de cinco avatares simples, sem precisar enviar foto.

**Why this priority**: dá identidade visual imediata e define a imagem de quem nunca escolheu nada.

**Independent Test**: entrar com um usuário novo, confirmar o avatar padrão, escolher outro e conferir que ele continua após sair e entrar.

**Acceptance Scenarios**:

1. **Given** um usuário que nunca escolheu imagem, **When** entra no sistema, **Then** vê o avatar padrão.
2. **Given** um Operador ou Gerente, **When** abre a escolha, **Then** vê exatamente cinco avatares, com o atual destacado.
3. **Given** um Operador ou Gerente, **When** escolhe um avatar e confirma, **Then** ele substitui a imagem anterior em todas as telas.
4. **Given** qualquer usuário, inclusive Gerente, **When** tenta trocar a imagem de outra pessoa, **Then** o pedido é recusado e nada muda.

---

### User Story 4 - Enviar uma foto (Priority: P3)

O usuário usa a própria foto no lugar do avatar.

**Why this priority**: é a opção mais pessoal, mas os avatares já atendem à identificação.

**Independent Test**: enviar uma foto válida, conferir a exibição, removê-la e confirmar a volta do avatar padrão; tentar enviar arquivos inválidos.

**Acceptance Scenarios**:

1. **Given** um Operador ou Gerente, **When** seleciona uma foto válida, **Then** vê uma prévia e só depois de confirmar ela passa a ser usada.
2. **Given** um arquivo de tipo não aceito ou grande demais, **When** o usuário tenta enviá-lo, **Then** o envio é recusado com o motivo e a imagem atual não muda.
3. **Given** um envio interrompido, **When** o usuário volta à tela, **Then** a imagem anterior continua valendo e é possível tentar de novo.
4. **Given** um usuário com foto, **When** a remove, **Then** o avatar padrão volta e a foto deixa de estar disponível.

### Edge Cases

- **Foto indisponível:** se a imagem não puder ser carregada, aparece o avatar padrão e o restante do sistema funciona normalmente.
- **Armazenamento de fotos fora do ar:** só o envio de foto falha. Consultar o perfil, escolher avatar e registrar lançamentos continuam funcionando.
- **Conteúdo disfarçado:** um arquivo que não é imagem, mas tem nome de imagem, é recusado.
- **Autorização de envio vencida:** o usuário é avisado e pode pedir o envio de novo, sem perder a imagem atual.
- **Duas edições ao mesmo tempo:** quem salva por último é avisado de que os dados mudaram e revê os valores antes de confirmar.
- **E-mail já usado por outro usuário:** a alteração é recusada com mensagem clara.
- **Mudança durante a sessão:** a permissão exibida é sempre a que o sistema aplica naquele momento.

## Requirements *(mandatory)*

### Functional Requirements

**Consulta**

- **FR-001**: O sistema DEVE oferecer, em todas as telas autenticadas, um menu de perfil acessível pela imagem do usuário.
- **FR-002**: O menu DEVE mostrar nome, nome de usuário, e-mail, empresa e perfil de acesso do usuário autenticado.
- **FR-003**: O menu DEVE listar as permissões em linguagem comum e indicar, para cada uma, se é permitida ou não. A lista DEVE corresponder ao que o sistema aplica.

**Edição**

- **FR-004**: O Gerente DEVE poder editar os dados do perfil; o Operador NÃO DEVE.
- **FR-005**: O alcance da edição pelo Gerente DEVE ser o próprio perfil e o dos demais usuários da mesma empresa, Operadores ou Gerentes.
- **FR-006**: Os campos editáveis DEVEM ser somente nome e e-mail.
- **FR-007**: Nome de usuário, empresa e perfil de acesso NÃO DEVEM ser editáveis.
- **FR-008**: O sistema DEVE validar os dados antes de salvar: nome com 2 a 100 caracteres e e-mail em formato válido e não usado por outro usuário.
- **FR-009**: Toda alteração DEVE registrar quem fez, em qual usuário, quando e quais campos mudaram, sem copiar os valores para registros de operação.

**Imagem do perfil**

- **FR-010**: O sistema DEVE oferecer exatamente cinco avatares simples, um deles definido como padrão.
- **FR-011**: Usuário sem imagem escolhida DEVE aparecer com o avatar padrão.
- **FR-012**: A troca da imagem DEVE ser permitida a todos os usuários, cada um somente para a própria imagem. Nem o Gerente DEVE poder trocar a imagem de outro usuário.
- **FR-013**: O sistema DEVE aceitar fotos JPEG, PNG ou WebP de até 5 MB e recusar as demais com o motivo.
- **FR-014**: O sistema DEVE conferir o conteúdo do arquivo, e não só o nome ou o tipo informado, antes de usar a foto.
- **FR-015**: A foto DEVE ser enviada direto ao armazenamento por uma autorização temporária, válida por até 5 minutos e só para aquele usuário, aquele arquivo e os limites da FR-013.
- **FR-016**: O usuário DEVE ver uma prévia e confirmar antes de a foto substituir a imagem atual.
- **FR-017**: O usuário DEVE poder remover a própria foto, voltando ao avatar padrão.
- **FR-018**: Foto substituída, removida ou enviada sem confirmação DEVE ser apagada em até 24 horas.
- **FR-019**: Informações ocultas na foto, como local e aparelho, DEVEM ser retiradas antes de ela ser exibida.

**Segurança**

- **FR-020**: Toda permissão DEVE ser validada no servidor, e não só escondida na tela.
- **FR-021**: As fotos NÃO DEVEM ser públicas. Só usuários autenticados da mesma empresa DEVEM poder vê-las.
- **FR-022**: Nenhum usuário DEVE poder ver ou alterar dados e imagens de outra empresa.
- **FR-023**: Autorizações de envio, fotos e dados pessoais NÃO DEVEM aparecer em registros de operação.

**Isolamento e acesso**

- **FR-024**: Uma falha nesta funcionalidade NÃO DEVE impedir o registro de lançamentos.
- **FR-025**: As telas DEVEM atender aos requisitos NFR-011 e NFR-012 da spec 001: uso completo a partir de 360 px, só com o teclado e WCAG 2.2 nível AA. Cada avatar DEVE ter descrição em texto.

### Key Entities

- **Perfil do usuário**: nome, nome de usuário, e-mail, empresa e perfil de acesso. Pertence a uma única empresa.
- **Permissão**: ação do sistema, com descrição e situação (permitida ou não). Deriva do perfil de acesso.
- **Avatar**: uma das cinco imagens prontas, com descrição. Uma é a padrão.
- **Imagem do perfil**: o avatar escolhido ou a foto enviada. Há no máximo uma em uso por usuário.
- **Registro de alteração**: autor, usuário alterado, momento e campos modificados.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: O usuário encontra seus dados e permissões em até 10 segundos e no máximo 2 cliques, a partir de qualquer tela.
- **SC-002**: Em 100% dos casos testados, a permissão exibida coincide com o que o sistema permite ou recusa.
- **SC-003**: 100% das tentativas de edição sem permissão, ou sobre outra empresa, são recusadas sem mudar nada.
- **SC-004**: O usuário troca o avatar em até 30 segundos e envia uma foto de 5 MB em até 1 minuto, em conexão de 10 Mbps.
- **SC-005**: 100% dos arquivos fora dos tipos e do tamanho aceitos são recusados, inclusive os disfarçados de imagem.
- **SC-006**: Com o armazenamento de fotos fora do ar, 100% dos lançamentos continuam sendo registrados.
- **SC-007**: Nenhuma foto pode ser aberta por quem não está autenticado na mesma empresa.
- **SC-008**: Todas as telas novas passam na verificação automática de acessibilidade em 360 e 1280 px.

## Assumptions

- **Fora do escopo:** troca de senha, mudança do perfil de acesso de um usuário, novos perfis de acesso, exclusão de usuários e preferências como idioma e tema. Criar e desabilitar usuários é da spec 006.
- A edição dos dados de outros usuários parte da lista de usuários da spec 006, da qual esta parte depende. A consulta, a edição do próprio perfil e a imagem não dependem dela.
- Os usuários e a autenticação continuam no provedor de identidade atual.
- As permissões seguem os perfis já definidos na spec 001; nenhuma regra de acesso muda.
- Tipos aceitos, limite de 5 MB, validade de 5 minutos e prazo de 24 horas são valores adotados aqui, pois o pedido não os informa.
- A foto é dado pessoal: serve só para identificar o usuário no sistema.

**Restrições técnicas do solicitante, a detalhar no plan:**

- As fotos ficam em um bucket S3 próprio, com envio por URL pré-assinada e criação por Terraform, na região `us-east-2` (PRD RNF-011).
- O nome pedido, `imagen_profile`, não é aceito pelo S3: `_` é proibido e o nome precisa ser único entre todas as contas da AWS. Adota-se `imagen-profile` com um sufixo da conta.
- A URL pré-assinada vale só para as fotos. A exportação de relatórios continua com download autenticado, como já decidido.
