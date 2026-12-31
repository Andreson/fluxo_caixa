# Implementation Plan: Subpacotes por Papel da Classe

**Spec**: [spec.md](spec.md) | **Data**: 2026-12-31

## Resumo

Acrescentar ao `.claude/hooks/guardas.py` a regra da FR-002 e mover as classes atuais com `git mv`. O script de movimentação usou o classificador do próprio hook, para a regra e o resultado não divergirem.

## Contexto técnico

Python 3 sem dependências no hook; Java 21 e Maven nos cinco módulos. Sem mudança de banco, mensagens, contratos ou configuração dos serviços.

## Constituição

| Princípio | Situação | Como é atendido |
| :--- | :---: | :--- |
| III. Segregação | Passa | As fronteiras entre bancos continuam verificadas pelo mesmo hook |
| V. Testes | Passa | Suíte completa sem remover testes; cobertura mínima mantida nos novos pacotes |
| VII. Contratos | Passa | `swagger.yaml` gerado de novo e comparado |

Os demais princípios não são afetados.

## Decisões

- **S1. Papel pelo conteúdo:** o hook lê tipo, anotações e nome, ignorando comentários e textos. Na edição, monta o arquivo final antes de classificar.
- **S2. Destino fixo:** depende só do pacote e do papel, nunca das classes vizinhas. Por isso `infrastructure/<pacote>/model` é sempre exigido para dados.
- **S3. Duas etapas:** `pre` recusa a gravação; `stop` revisa tudo e pega o que foi feito pela IDE ou pelo terminal.
- **S4. `record` de domínio é dado:** fica em `domain/model` mesmo com regra própria, porque a regra trata só dos seus valores.
- **S5. Dados internos:** os `Comando` viraram `ComandoRegistro` e `ComandoEstorno`, para não repetir o nome no mesmo pacote. `Controle`, `Saldo` e `Total` foram para `mongo/entities`.
- **S6. Cobertura:** o JaCoCo filtrava pelos nomes exatos `domain` e `application`; sem incluir os subpacotes, o mínimo de 80% deixaria de ser cobrado sem aviso.

## Alternativa não adotada

Teste de arquitetura no build (ArchUnit): bloquearia também quem não usa o Claude Code, mas exige dependência nova e está fora do escopo da spec.
