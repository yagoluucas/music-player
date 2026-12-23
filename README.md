# Muusica para Android

## Instalar no celular

Abra a [versão mais recente](https://github.com/yagoluucas/music-player/releases/latest) no celular e baixe o arquivo `Muusica-<versão>.apk` em **Assets**. O app usa a distribuição limitada do Android e requer um aparelho autorizado. Para atualizar, instale sobre a versão anterior sem desinstalar.

## Como entregar uma atualização

A partir da versão 2.2.0, o Muusica consulta as [releases públicas do projeto](https://github.com/yagoluucas/music-player/releases) ao abrir. Para conferir a qualquer momento, toque em **Configurações → Verificar atualizações**. Se houver uma versão mais nova, toque em **Baixar APK**, abra o arquivo e confirme a atualização no Android. Mantenha a instalação atual para preservar a biblioteca e as playlists.

1. Em `app/build.gradle.kts`, aumente o `versionCode` e o `versionName`. A versão 2.5.0 usa o código 19.
2. Na raiz deste projeto, execute `.\gerar-apk.ps1` no PowerShell com o usuário do Windows que possui a chave original. O script compila, executa os testes, assina, confere o certificado e salva o arquivo em `dist`.
3. No GitHub, [crie uma release](https://github.com/yagoluucas/music-player/releases/new) com a tag correspondente, por exemplo `v2.5.0`, e anexe o arquivo assinado `Muusica-2.5.0.apk` sem mudar o nome. Publique como versão estável mais recente. Um commit, um rascunho ou uma prévia não acionam o aviso.
4. Confira no celular usando a opção em Configurações. A checagem automática ao abrir tem intervalo de seis horas. Com notificações permitidas, o Android também pode checar em segundo plano a cada doze horas, conforme a conexão e a bateria. Após reiniciar o celular, abra o Muusica para agendar as verificações novamente.

O identificador `br.com.yagoluucas.muusica` e a assinatura precisam permanecer os mesmos. Guarde a chave privada e a senha em um backup protegido. A senha local usa a proteção da conta do Windows. Não publique chaves, senhas ou arquivos de cookies.

Com o GitHub CLI autenticado, use `.\gerar-apk.ps1 -Publicar` no Windows para compilar, testar, assinar e publicar em um comando. Execute no commit já enviado ao GitHub e com o repositório limpo.

## Biblioteca, estatísticas e mixes

O menu **⋮** da Biblioteca reúne **Estatísticas**, **Meus mixes** e **Configurações**. O botão da fila continua ao lado. As quatro abas inferiores permanecem iguais.

Em **Estatísticas**, toque em **Ativar estatísticas** para começar a registrar dados locais a partir de agora. A lista antiga de recentes não permite reconstruir reproduções anteriores. Os períodos incluem hoje, 7 dias, 30 dias, o ano atual e todo o período de registro. Toque em uma faixa do ranking para ouvir a seleção.

- Uma execução conta uma vez após 30 segundos ou metade da música, o que ocorrer primeiro. A pausa interrompe a contagem de tempo. Avançar a posição manualmente não soma os segundos pulados.
- Cada gravação é identificada pelo ID local. Ouvir cinco vezes a mesma gravação soma cinco reproduções e uma música única. O tempo ouvido inclui também trechos curtos.
- **Estatísticas → ⋮** permite pausar, retomar e apagar o histórico. Pausar também interrompe a atualização das recentes. A fila e o ciclo sem repetição precisam guardar a posição e os IDs para continuar funcionando. Apagar o histórico reinicia o progresso dos ciclos e preserva a fila, os arquivos, os favoritos e as playlists.
- **Meus mixes** usa somente as músicas disponíveis no aparelho. Escolha entre as mais ouvidas em 30 dias, redescobrir faixas, músicas sem reprodução contabilizada e até 30 minutos de favoritas pouco ouvidas. Cada mix tem até 30 faixas.

## Fila e aleatório

**Configurações → Modo aleatório** define o próximo embaralhamento. O modo comum mantém a ordem aleatória tradicional. **Menos repetições** coloca as recentes mais para o fim. **Sem repetir até o fim** guarda o ciclo da Biblioteca, dos Favoritos e de cada playlist separadamente. Uma faixa entra no ciclo quando começa a tocar. Ao terminar, toque em reproduzir para recomeçar. Ainda dá para escolher uma faixa manualmente. O botão de repetição do player oferece parar no fim, repetir a fila ou repetir uma faixa.

Em **⋮** na música, escolha **Tocar a seguir** ou **Adicionar ao fim da fila**. Na fila ou na playlist, mantenha pressionado e arraste para reordenar. Remover uma faixa da fila permite desfazer e mantém o arquivo. O ícone de playlist no alto da fila salva a sequência. O menu do player permite adicionar a música atual a uma playlist ou compartilhá-la.

## Letras e reprodução

Na tela de reprodução, toque em **Letra** para trocar a capa pela letra. Toque em um verso sincronizado para ir àquele trecho. Depois de rolar a letra manualmente, toque em **Acompanhar** para voltar à rolagem automática. Em **Ajustar tempo**, use os botões de menos e mais para adiantar ou atrasar a letra em passos de meio segundo. O ajuste vale só para a música atual.

Por padrão, o Muusica busca letras quando você abre **Letra**. Em **Configurações → Letras e privacidade**, também é possível buscar ao baixar cada música ou usar só as letras salvas. A busca online envia título e artista ao [LRCLIB](https://lrclib.net/docs). A busca automática mantém a verificação de artista, título e duração e pode testar uma consulta sem etiquetas como “Legendado” ou “Tradução”. O nome do arquivo, sua identificação e os ajustes de tempo permanecem intactos.

Se a letra não aparecer, toque em **Escolher outra letra**. Revise o título e o artista antes de buscar. Outra gravação pode ter letra ou andamento diferentes. Uma escolha manual fica em texto sem sincronização e pode ser desfeita.

Na Biblioteca, digite um verso e ative **Buscar nas letras salvas**. A busca funciona offline, ignora acentos e pontuação e não envia o trecho digitado. Se o verso tiver marcação de tempo, tocar no resultado abre a música nesse ponto.

Ao reabrir o app, a última sessão volta em pausa. A fila mantém a ordem das músicas, inclusive no aleatório, e ignora arquivos removidos. A posição é salva ao pausar, mudar de trecho e sair da tela, além de uma vez a cada cinco segundos durante a reprodução. **Encerrar** na notificação descarta a sessão.

## Biblioteca e downloads

No YouTube ou YouTube Music, toque em **Compartilhar → Muusica**. O app abre o link em **Downloads**. Para links que contêm vídeo e playlist, escolha **Música** ou **Playlist**. O áudio só começa a baixar quando você confirma.

Em **Downloads → Playlist**, cole um link de playlist do YouTube ou YouTube Music. Toque em **Ver músicas** se a prévia ainda não tiver aberto. A lista mostra as capas, os títulos e as durações que o YouTube disponibiliza. Todas as faixas disponíveis começam marcadas. Toque na faixa para mudar a seleção ou em **Desmarcar todas** para começar do zero. O botão de confirmação mostra quantas músicas faltam baixar. Você pode navegar pelas outras abas enquanto o download continua.

A opção **Criar playlist no Muusica** começa desmarcada. Ao marcá-la, dê um nome à playlist. O app reúne músicas já disponíveis e novas na ordem escolhida, inclusive posições repetidas. **Ouvir seleção** monta uma fila temporária. Se houver falhas, abra **Revisar pendentes** para tentar de novo só as que faltaram ou salvar a lista com as disponíveis. O resultado e as pendências ficam em memória até a substituição da seleção ou o fim do processo. Os arquivos concluídos continuam no celular.

O Muusica baixa cada ID de vídeo uma vez. Um título parecido serve apenas de aviso. Vídeos diferentes ou arquivos antigos sem ID verificado nunca dispensam o download pelo nome. Uma playlist privada exige uma sessão com acesso a ela. Mixes de rádio do YouTube mudam continuamente, por isso a prévia mostra até 50 sugestões. Em **Música**, o download continua individual mesmo quando o link do vídeo inclui uma playlist.

Para apagar uma faixa do celular, mantenha a música pressionada ou toque nos três pontos e escolha **Excluir música**. Para uma música recuperada, o Android pode pedir permissão para alterar a pasta antiga. Selecione **Downloads → MinhasMusicas → Usar esta pasta**. Confira o nome do arquivo e confirme em **Excluir**. A faixa também sai dos favoritos, das playlists, do histórico e da fila. Para manter o arquivo e mudar apenas a sequência de reprodução, use **Remover da fila**.

O Muusica continua lendo a pasta `Download/MinhasMusicas` enquanto a autorização concedida na versão anterior permanecer válida. Os arquivos continuam na pasta original. Se a permissão for perdida e houver registro de uso anterior, **Configurações → Reconectar músicas antigas** permite autorizar novamente a leitura apenas dessa pasta. A lista inclui M4A, MP3, FLAC e WAV diretamente nessa pasta. Subpastas e nomes típicos de mensagens são ignorados. Uma gravação renomeada como música e colocada nessa pasta ainda pode aparecer.

O app salva M4A em `Music/MinhasMusicas`. No Android 10 ou superior, na pasta atual consulta somente arquivos identificados pelo Android como criados pelo próprio app. Uma reinstalação pode perder esse vínculo. No Android 7 a 9, o app usa registros privados dos downloads. Para migrar arquivos anteriores nessas versões, confere a pasta, o padrão do nome e a data entre a instalação e a atualização. O Android antigo não fornece o autor do arquivo. A filtragem preserva os arquivos externos no aparelho.

O Gradle obtém o [yt-dlp](https://github.com/yt-dlp/yt-dlp/releases) ao preparar o build e verifica o SHA-256 fixado. Para atualizar esse componente, revise `ytDlpVersion` e `ytDlpSha256` em `app/build.gradle.kts` junto com a próxima versão do APK. As prévias automáticas consultam o YouTube sem usar a sessão importada. Para uma playlist privada, use **Ver com minha sessão do YouTube**. A autorização para baixar com a conta vale para aquela operação. Remova a sessão em **Downloads → Opções avançadas**.

Novas sessões importadas são protegidas por uma chave do Android Keystore e ficam fora do backup. O app tenta migrar a sessão da versão anterior na inicialização. Se a migração falhar, o arquivo antigo permanece na área privada sem backup e a operação autenticada fica bloqueada até a migração ou nova importação. O componente de download usa uma cópia temporária na área privada enquanto autorizado. O app tenta excluí-la ao terminar e na próxima inicialização.

Projeto baseado no Music Player de Harsh H. Rajpurohit.
