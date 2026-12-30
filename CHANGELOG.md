# Histórico de alterações

## v2.0.0

### Mudanças
- **Registro e edição de doses**
  - Marcação de que já tomou o Ciclo 21 a qualquer momento, mesmo antes do horário habitual
  - Edição rápida do horário em que a pílula foi tomada ao tocar no registro
- **Histórico e aderência**
  - Nova tela dedicada de histórico acessível pelo botão no canto superior esquerdo
  - Resumo mensal no topo com doses corretas, atrasos, dias esquecidos e taxa de aderência
- **Notificações, alarme e semana de pausa**
  - Lembretes diários enviados cerca de 3 horas antes do horário definido para a pílula
  - Alarme e notificações pausados automaticamente durante a semana de pausa
  - Cálculo automático da data prevista de início no uso com pausas, com confirmação e edição manual no calendário
- **Setup inicial e backup**
  - Nova etapa logo após as permissões perguntando se é o primeiro uso ou permitindo importar um backup JSON e pular o restante do setup
- **Configurações e visual**
  - Tela de configurações dedicada para alterar o horário habitual, ativar/desativar alertas e gerenciar backups
  - Ícone de configurações redesenhado com visual mais minimalista
  - Tons mais escuros aplicados aos fundos do modo escuro na paleta Monokai Pro
- **Automação, página web e documentação**
  - Página web em arquivo único (`index.html`) com badge de versão, links para o APK e código-fonte da última release e link para `jukaze/ciclo21`
  - Workflow do GitHub Actions para compilar/publicar o APK nas releases, publicar o GitHub Pages e versionar no formato `major.regular.minor`
  - Adição de `README.md` e `LICENSE` em domínio público (Unlicense)

### Bugs corrigidos
- Isolamento do teste de alarme e do teste de notificação (3h antes) para que nunca alterem o registro do dia, horário tomado, adiamentos ou histórico
- Dias da semana de pausa não são mais contabilizados como atrasados ou esquecidos no histórico e no resumo mensal
- Correção na exibição do intervalo previsto da semana de pausa durante a confirmação da data de início no setup
- Correção de condição de corrida ao abrir o modal de importação JSON logo após retornar do seletor de arquivos nas configurações
- Correção na sobrecarga da ação de notificação usando `Icon.createWithResource`
- Ajustes no workflow de release para garantir compilação do APK em pushes de branch e deploy correto no GitHub Pages
