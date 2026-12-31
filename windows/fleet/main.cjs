const { app, BrowserWindow, ipcMain, session } = require('electron');
const path = require('path');
const os = require('os');
const fs = require('fs');
const { spawn } = require('child_process');

function voiceDirectory() {
  return app.isPackaged
    ? path.join(process.resourcesPath, 'voice')
    : path.join(__dirname, 'voice');
}

function voiceStatus() {
  const dir = voiceDirectory();
  const executable = path.join(dir, 'whisper-cli.exe');
  const model = path.join(dir, 'ggml-base.bin');
  return {
    available: fs.existsSync(executable) && fs.existsSync(model),
    executable: fs.existsSync(executable),
    model: fs.existsSync(model)
  };
}

ipcMain.handle('rahbar-voice:status', () => voiceStatus());

ipcMain.handle('rahbar-voice:transcribe', async (_event, base64Wav) => {
  const status = voiceStatus();
  if (!status.available) {
    throw new Error('موتور گفتار آفلاین یا مدل فارسی نصب نشده است.');
  }
  if (typeof base64Wav !== 'string' || base64Wav.length < 100 || base64Wav.length > 45 * 1024 * 1024) {
    throw new Error('فایل صوتی نامعتبر یا بیش از اندازه بزرگ است.');
  }

  const dir = voiceDirectory();
  const executable = path.join(dir, 'whisper-cli.exe');
  const model = path.join(dir, 'ggml-base.bin');
  const tempDir = fs.mkdtempSync(path.join(os.tmpdir(), 'rahbar-voice-'));
  const wavPath = path.join(tempDir, 'mission.wav');
  const outputBase = path.join(tempDir, 'transcript');

  try {
    const audio = Buffer.from(base64Wav, 'base64');
    if (audio.length < 44 || audio.toString('ascii', 0, 4) !== 'RIFF' || audio.toString('ascii', 8, 12) !== 'WAVE') {
      throw new Error('ساختار صدای ضبط‌شده معتبر نیست.');
    }
    fs.writeFileSync(wavPath, audio);

    const result = await new Promise((resolve, reject) => {
      const args = ['-m', model, '-f', wavPath, '-l', 'fa', '-nt', '-np', '-t', String(Math.max(1, Math.min(4, os.cpus().length - 1))), '-otxt', '-of', outputBase];
      const child = spawn(executable, args, { cwd: dir, windowsHide: true });
      let stderr = '';
      let settled = false;
      const timer = setTimeout(() => {
        if (!settled) {
          settled = true;
          child.kill();
          reject(new Error('زمان پردازش صدا تمام شد؛ لطفاً جمله کوتاه‌تری ضبط کنید.'));
        }
      }, 180000);
      child.stderr.on('data', chunk => { stderr += chunk.toString(); });
      child.on('error', error => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        reject(error);
      });
      child.on('close', code => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        if (code !== 0) return reject(new Error('پردازش صوت انجام نشد. ' + stderr.slice(-1200)));
        try {
          resolve(fs.readFileSync(outputBase + '.txt', 'utf8').trim());
        } catch {
          resolve('');
        }
      });
    });
    return { text: result };
  } finally {
    try { fs.rmSync(tempDir, { recursive: true, force: true }); } catch {}
  }
});

function createWindow() {
  const win = new BrowserWindow({
    width: 1280,
    height: 900,
    minWidth: 900,
    minHeight: 650,
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  });
  win.loadFile(path.join(__dirname, 'index.html'));
}

app.whenReady().then(() => {
  session.defaultSession.setPermissionRequestHandler((_webContents, permission, callback, details) => {
    const audioOnly = permission === 'media' && Array.isArray(details?.mediaTypes) && details.mediaTypes.includes('audio') && !details.mediaTypes.includes('video');
    callback(audioOnly);
  });
  createWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
