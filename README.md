# Muusica para Android

## Instalar no celular

Abra a [versão mais recente](https://github.com/yagoluucas/music-player/releases/latest) no celular e baixe o arquivo `Muusica-<versão>.apk` em **Assets**. O app usa a distribuição limitada do Android e requer um aparelho autorizado. Para atualizar, instale sobre a versão anterior sem desinstalar.

## Como entregar uma atualização

A partir da versão 2.2.0, o Muusica consulta as [releases públicas do projeto](https://github.com/yagoluucas/music-player/releases) ao abrir. Para conferir a qualquer momento, toque em **Configurações → Verificar atualizações**. Se houver uma versão mais nova, toque em **Baixar APK**, abra o arquivo e confirme a atualização no Android. Mantenha a instalação atual para preservar a biblioteca e as playlists.

1. Em `app/build.gradle.kts`, aumente o `versionCode` e o `versionName`. A versão 2.4.0 usa o código 18.
2. Na raiz deste projeto, execute `.\gerar-apk.ps1` no PowerShell com o usuário do Windows que possui a chave original. O script compila, executa os testes, assina, confere o certificado e salva o arquivo em `dist`.
3. No GitHub, [crie uma release](https://github.com/yagoluucas/music-player/releases/new) com a tag correspondente, por exemplo `v2.4.0`, e anexe o arquivo assinado `Muusica-2.4.0.apk` sem mudar o nome. Publique como versão estável mais recente. Um commit, um rascunho ou uma prévia não acionam o aviso.
4. Confira no celular usando a opção em Configurações. A checagem automática ao abrir tem intervalo de seis horas. Com notificações permitidas, o Android também pode checar em segundo plano a cada doze horas, conforme a conexão e a bateria. Após reiniciar o celular, abra o Muusica para agendar as verificações novamente.

O identificador `br.com.yagoluucas.muusica` e a assinatura precisam permanecer os mesmos. Guarde a chave privada e a senha em um backup protegido. A senha local usa a proteção da conta do Windows. Não publique chaves, senhas ou arquivos de cookies.

Com o GitHub CLI autenticado, use `.\gerar-apk.ps1 -Publicar` no Windows para compilar, testar, assinar e publicar em um comando. Execute no commit já enviado ao GitHub e com o repositório limpo.

## Letras e reprodução

Na tela de reprodução, toque em **Letra** para trocar a capa pela letra. Toque em um verso sincronizado para ir àquele trecho. Depois de rolar a letra manualmente, toque em **Acompanhar** para voltar à rolagem automática. Em **Ajustar tempo**, use os botões de menos e mais para adiantar ou atrasar a letra em passos de meio segundo. O ajuste vale só para a música atual.

O app procura a letra ao salvar cada download e quando você abre **Letra** em uma faixa que ainda não tem uma cópia local. A consulta ao [LRCLIB](https://lrclib.net/docs) envia título e artista. O app compara a duração no celular e salva a letra encontrada para uso offline. Clipes, remixes e versões ao vivo podem ter outra duração. Algumas gravações têm apenas texto ou não têm letra disponível.

Ao reabrir o app, a última sessão volta em pausa. A fila mantém a ordem das músicas, inclusive no aleatório, e ignora arquivos removidos. A posição é salva ao pausar, mudar de trecho e sair da tela, além de uma vez a cada cinco segundos durante a reprodução. **Encerrar** na notificação descarta a sessão.

## Biblioteca e downloads

No YouTube ou YouTube Music, toque em **Compartilhar → Muusica**. O app abre o link em **Downloads**. Para links que contêm vídeo e playlist, escolha **Música** ou **Playlist**. O áudio só começa a baixar quando você confirma.

Em **Downloads → Playlist**, cole um link de playlist do YouTube ou YouTube Music. Toque em **Ver músicas** se a prévia ainda não tiver aberto. A lista mostra as capas, os títulos e as durações que o YouTube disponibiliza. Todas as faixas disponíveis começam marcadas. Toque na faixa para mudar a seleção ou em **Desmarcar todas** para começar do zero. Toque em **Baixar músicas selecionadas** para confirmar. Você pode navegar pelas outras abas enquanto o download continua.

O Muusica baixa cada vídeo selecionado uma vez e pula os downloads já identificados na pasta atual. Uma playlist privada exige uma sessão com acesso a ela. Mixes de rádio do YouTube mudam continuamente, por isso a prévia mostra até 50 sugestões. Em **Música**, o download continua individual mesmo quando o link do vídeo inclui uma playlist.

Para apagar uma faixa do celular, mantenha a música pressionada ou toque nos três pontos e escolha **Excluir música**. Para uma música recuperada, o Android pode pedir permissão para alterar a pasta antiga. Selecione **Downloads → MinhasMusicas → Usar esta pasta**. Confira o nome do arquivo e confirme em **Excluir**. A faixa também sai dos favoritos, das playlists, do histórico e da fila. Para manter o arquivo e mudar apenas a sequência de reprodução, use **Remover da fila**.

O Muusica continua lendo a pasta `Download/MinhasMusicas` enquanto a autorização concedida na versão anterior permanecer válida. Os arquivos continuam na pasta original. Se a permissão for perdida, esta versão não oferece uma nova autorização. A lista inclui M4A, MP3, FLAC e WAV diretamente nessa pasta. Subpastas e nomes típicos de mensagens são ignorados. Uma gravação renomeada como música e colocada nessa pasta ainda pode aparecer.

O app salva M4A em `Music/MinhasMusicas`. No Android 10 ou superior, na pasta atual consulta somente arquivos identificados pelo Android como criados pelo próprio app. Uma reinstalação pode perder esse vínculo. No Android 7 a 9, o app usa registros privados dos downloads. Para migrar arquivos anteriores nessas versões, confere a pasta, o padrão do nome e a data entre a instalação e a atualização. O Android antigo não fornece o autor do arquivo. A filtragem preserva os arquivos externos no aparelho.

O Gradle obtém o [yt-dlp](https://github.com/yt-dlp/yt-dlp/releases) ao preparar o build e verifica o SHA-256 fixado. Para atualizar esse componente, revise `ytDlpVersion` e `ytDlpSha256` em `app/build.gradle.kts` junto com a próxima versão do APK. A sessão opcional do YouTube fica fora do backup do Android e pode ser removida em **Downloads → Opções avançadas**.

Projeto baseado no Music Player de Harsh H. Rajpurohit.
