# Instalação e Permissões

## Baixando e instalando o APK

1. Acesse a [última release](https://github.com/jukaze/ciclo21/releases/latest) (ou a página web do projeto).
2. Baixe o arquivo `Ciclo21-<versão>.apk` e confirme a instalação no Android.
3. Ao abrir o app pela primeira vez, será iniciado o **Setup inicial**.

## Permissões recomendadas

Na primeira tela do setup, ative as permissões para que o lembrete prévio (3h antes) e o alarme funcionem mesmo com a tela bloqueada ou em modo de economia:

- **Desativar otimização de bateria:** impede que o sistema suspenda alarmes em segundo plano.
- **Notificações:** necessária para exibir o lembrete 3h antes e a notificação do alarme ativo.
- **Alarmes e lembretes exatos:** garante o disparo no minuto exato configurado.
- **Tela cheia na tela de bloqueio:** permite abrir a tela de confirmação do alarme com o aparelho bloqueado.

## Primeiro uso ou restauração de backup

Logo após a tela de permissões, o setup pergunta se você já utilizou o Ciclo21 antes:

- **É minha primeira vez:** segue para escolha do modo de uso (com pausas ou contínuo), datas do ciclo e horário habitual.
- **Importar backup JSON:** abre o seletor de arquivos do Android para carregar um backup `.json` válido e, em caso de sucesso, restaura os dados, agenda os alertas e pula o restante do setup direto para a tela principal.

## Configuração no meio do ciclo (modo com pausas)

Caso escolha **Uso com pausas (21 dias + 7 dias de pausa)** e já esteja utilizando o anticoncepcional:

1. Selecione o início da sua semana de pausa no calendário.
2. O app calcula automaticamente a **data prevista de início** do ciclo (21 dias antes) e pergunta se está correta.
3. Você pode confirmar a data sugerida ou tocar para **editar manualmente no calendário**.
