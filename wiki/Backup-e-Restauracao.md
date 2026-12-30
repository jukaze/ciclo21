# Backup e Restauração

## Auto Backup do Android

O Ciclo21 inclui suporte ao **Android Auto Backup** (`CicloBackupAgent`) para salvar automaticamente as preferências (`ciclo21_prefs.xml`) e os dados (`ciclo21_data.json`) na conta do dispositivo, além de transferência entre aparelhos.

## Portabilidade com JSON (Schema v3)

Em **Configurações → Backup e Portabilidade JSON (v3)** é possível:

- **Exportar arquivo `.json`:** salva um arquivo (`ciclo21_backup_v3.json`) no local escolhido pelo usuário via Storage Access Framework.
- **Copiar JSON para área de transferência:** copia todo o estado atual e o histórico formatados em JSON.
- **Importar arquivo `.json`:** restaura os dados escolhendo entre:
  - **Mesclar com dados atuais** (mantém registros existentes e adiciona/atualiza os importados)
  - **Substituir dados atuais** (sobrescreve toda a configuração e o histórico)

> **Dica:** Você também pode importar seu backup `.json` logo após conceder as permissões na **primeira abertura do app**, pulando todo o restante do setup.

## Estrutura do arquivo JSON

- `schemaVersion`: versão do esquema (`3`)
- `config`: preferências de modo de uso, data de início, semana de pausa, horário habitual, tema e alertas
- `history`: lista de registros diários (`date`, `status`, `expectedTime`, `takenTime`, `delayMinutes`)
