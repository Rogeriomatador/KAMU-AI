# KAMU Assistente — protótipo Android

Primeira prova de conceito do assistente de mesa usando o próprio celular.

## O que já testa

- interface em tela cheia com rosto animado;
- entrada de texto;
- reconhecimento de voz do Android;
- resposta falada pelo Text-to-Speech do Android;
- captura de uma imagem pela câmera e envio junto da pergunta;
- chamada à OpenAI Responses API;
- indicação de celular conectado ou desconectado do carregador;
- chave da API mantida somente na memória da sessão.

## Limites desta versão

- ainda não inicia sozinho ao conectar o carregador, porque o Android restringe a abertura de telas por aplicativos em segundo plano;
- usa o aplicativo de câmera do celular e recebe uma imagem reduzida, suficiente para validar a visão;
- não possui palavra de ativação contínua;
- não controla aparelhos físicos.

## Teste

1. Baixe o artefato `KAMU-Android-Debug` gerado pelo GitHub Actions.
2. Extraia e instale `app-debug.apk` no Android.
3. Abra o KAMU e conceda as permissões solicitadas.
4. Pressione **Configurar IA** e informe uma chave de API temporária.
5. Use **Ouvir**, **Ver** ou escreva uma pergunta e pressione **Enviar**.

A assinatura do ChatGPT e a cobrança da API são separadas. Nenhuma chave deve ser adicionada aos arquivos do repositório.
