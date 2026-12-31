const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('rahbarVoice', {
  getStatus: () => ipcRenderer.invoke('rahbar-voice:status'),
  transcribeWav: (base64Wav) => ipcRenderer.invoke('rahbar-voice:transcribe', base64Wav)
});
