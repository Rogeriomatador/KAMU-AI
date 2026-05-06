const {contextBridge,ipcRenderer}=require('electron');
contextBridge.exposeInMainWorld('kamu',{
enviarMensagem:m=>ipcRenderer.send('msg',m),
treinar:c=>ipcRenderer.send('treinar',c),
receberEstado:cb=>ipcRenderer.on('estado',(e,d)=>cb(d)),
receberTreino:cb=>ipcRenderer.on('treino-resultado',(e,d)=>cb(d)),
receberCrescimento:cb=>ipcRenderer.on('crescimento-offline',(e,d)=>cb(d)),
lerDNA:()=>ipcRenderer.invoke('ler-dna')
});