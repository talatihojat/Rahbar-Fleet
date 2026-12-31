(() => {
  'use strict';

  const byId = id => document.getElementById(id);
  const faDigits = value => String(value || '').replace(/[۰-۹٠-٩]/g, ch => {
    const p = '۰۱۲۳۴۵۶۷۸۹'.indexOf(ch);
    if (p >= 0) return String(p);
    const a = '٠١٢٣٤٥٦٧٨٩'.indexOf(ch);
    return a >= 0 ? String(a) : ch;
  });
  const clean = value => faDigits(value).replace(/[،,؛;]/g, ' ').replace(/\s+/g, ' ').trim();
  const norm = value => clean(value).toLowerCase().replace(/ي/g, 'ی').replace(/ك/g, 'ک');

  function setValue(id, value) {
    const el = byId(id);
    if (!el || value == null || value === '') return false;
    el.value = value;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    return true;
  }

  function chooseOption(id, phrase) {
    const el = byId(id);
    if (!el || !phrase) return false;
    const target = norm(phrase);
    const options = [...el.options].filter(o => o.value);
    const match = options.find(o => norm(o.textContent).includes(target) || target.includes(norm(o.textContent)));
    if (!match) return false;
    el.value = match.value;
    el.dispatchEvent(new Event('change', { bubbles: true }));
    return true;
  }

  function extractTime(text, words) {
    const re = /(?:^|\s)([0-2]?\d)\s*[:٫.]\s*([0-5]\d)(?=\s|$)/g;
    const found = [];
    let m;
    while ((m = re.exec(text))) {
      const h = Number(m[1]), min = Number(m[2]);
      if (h < 24) found.push(`${String(h).padStart(2, '0')}:${String(min).padStart(2, '0')}`);
    }
    if (found.length) return found;
    const spoken = [
      ['هفت و نیم', '07:30'], ['هفت و سی', '07:30'], ['هشت و نیم', '08:30'],
      ['نه و نیم', '09:30'], ['نه و سی', '09:30'], ['ده و نیم', '10:30'],
      ['یازده و نیم', '11:30'], ['دوازده و نیم', '12:30'],
      ['سیزده و نیم', '13:30'], ['چهارده و نیم', '14:30'],
      ['پانزده و نیم', '15:30'], ['شانزده و نیم', '16:30'],
      ['هفده و نیم', '17:30'], ['هجده و نیم', '18:30']
    ];
    for (const [spokenText, time] of spoken) if (norm(text).includes(norm(spokenText))) found.push(time);
    return found;
  }

  function parseMission(text) {
    const t = clean(text);
    const result = {};
    const times = extractTime(t);
    if (times[0]) result.go = times[0];
    if (times[1]) result.back = times[1];

    const km = t.match(/(?:کیلومتر|مسافت|رفت\s*و\s*برگشت|کارکرد)\s*(?:حدوداً|حدود|به\s*میزان)?\s*(\d{1,6})/);
    if (km) result.km = km[1];

    const extra = t.match(/(?:اضافه\s*کار|اضافه‌کار|اضافه)\s*(\d{1,3})\s*(?:ساعت|ساعته)?/);
    if (extra) result.extra = extra[1];

    const date = t.match(/(?:تاریخ|روز)\s*(\d{1,2})[\/\-](\d{1,2})[\/\-](\d{2,4})/);
    if (date) result.date = `${date[1].padStart(2,'0')}/${date[2].padStart(2,'0')}/${date[3]}`;

    const types = [['فردی','فردی'],['گروهی','گروهی']];
    for (const [key, val] of types) if (norm(t).includes(key)) result.type = val;
    if (/صبح/.test(t)) result.shift = 'صبح';
    else if (/ظهر/.test(t)) result.shift = 'ظهر';
    else if (/شب/.test(t)) result.shift = 'شب';

    const destination = t.match(/(?:مقصد|محل\s*مأموریت|به\s*سمت)\s+(.+?)(?=\s+(?:ساعت|حرکت|برگشت|کیلومتر|مسافت|اضافه\s*کار|راننده|مرکز|واحد)\b|$)/);
    if (destination) result.destination = destination[1].trim();

    const notes = t.match(/(?:توضیحات|شرح)\s+(.+)$/);
    if (notes) result.notes = notes[1].trim();
    return result;
  }

  function applyTranscript(text) {
    const parsed = parseMission(text);
    const applied = [];
    if (parsed.go && setValue('mGo', parsed.go)) applied.push('ساعت حرکت');
    if (parsed.back && setValue('mBack', parsed.back)) applied.push('ساعت برگشت');
    if (parsed.km && setValue('mKm', parsed.km)) applied.push('کیلومتر');
    if (parsed.extra && setValue('mExtra', parsed.extra)) applied.push('اضافه‌کار');
    if (parsed.destination && setValue('mDestination', parsed.destination)) applied.push('مقصد');
    if (parsed.notes && setValue('mNotes', parsed.notes)) applied.push('توضیحات');
    if (parsed.type && chooseOption('mType', parsed.type)) applied.push('نوع مأموریت');
    if (parsed.shift && chooseOption('mShift', parsed.shift)) applied.push('نوبت');
    if (parsed.date && typeof window.setMissionDate === 'function') {
      try { window.setMissionDate(parsed.date); applied.push('تاریخ'); } catch (_) {}
    }

    // Match driver, center and requesting unit only against existing options;
    // never create a new record from a voice transcript.
    const selectText = (id, words) => {
      const el = byId(id);
      if (!el) return false;
      const candidates = [...el.options].filter(o => o.value);
      const hit = candidates.find(o => norm(text).includes(norm(o.textContent)));
      if (!hit) return false;
      el.value = hit.value;
      el.dispatchEvent(new Event('change', { bubbles: true }));
      return true;
    };
    if (selectText('mCenter')) applied.push('مرکز');
    if (selectText('mRequestUnit')) applied.push('واحد درخواست‌کننده');

    return { parsed, applied };
  }

  function addVoicePanel() {
    const page = byId('missions');
    if (!page || byId('rahbarVoicePanel')) return;
    const card = page.querySelector('.card');
    if (!card) return;
    const panel = document.createElement('section');
    panel.id = 'rahbarVoicePanel';
    panel.style.cssText = 'margin:12px 0;padding:12px;border:1px solid #c9dce6;border-radius:12px;background:#f4fafc';
    panel.innerHTML = `
      <div style="font-weight:800;color:#174a68;margin-bottom:7px">ثبت صوتی آفلاین مأموریت</div>
      <div style="font-size:12px;color:#526875;line-height:1.9;margin-bottom:9px">اطلاعات مأموریت را واضح بگویید؛ پس از تبدیل، فیلدها را بررسی کنید و سپس خودتان ذخیره کنید.</div>
      <div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center">
        <button type="button" id="rahbarVoiceStart" class="primary">🎙 شروع ضبط</button>
        <button type="button" id="rahbarVoiceStop" class="soft" disabled>پایان ضبط و تبدیل</button>
        <span id="rahbarVoiceStatus" role="status" style="font-size:12px;color:#526875">در حال بررسی موتور صوتی…</span>
      </div>
      <div id="rahbarVoiceText" style="font-size:12px;line-height:1.9;margin-top:8px;white-space:pre-wrap"></div>`;
    card.appendChild(panel);
    initializeVoice(panel);
  }

  async function initializeVoice(panel) {
    const start = byId('rahbarVoiceStart');
    const stop = byId('rahbarVoiceStop');
    const status = byId('rahbarVoiceStatus');
    const output = byId('rahbarVoiceText');
    const bridge = window.rahbarVoice;
    let stream = null, recorder = null, chunks = [];

    if (!bridge || typeof bridge.transcribeWav !== 'function') {
      status.textContent = 'اتصال موتور صوتی در این نسخه فعال نیست.';
      start.disabled = true;
      return;
    }
    try {
      const state = await bridge.getStatus();
      status.textContent = state && state.available ? 'موتور آفلاین آماده است.' : 'فایل موتور یا مدل صوتی در بسته برنامه پیدا نشد.';
      start.disabled = !(state && state.available);
    } catch (e) {
      status.textContent = 'بررسی موتور صوتی ناموفق بود.';
      start.disabled = true;
    }

    start.addEventListener('click', async () => {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true }, video: false });
        chunks = [];
        const mime = MediaRecorder.isTypeSupported('audio/webm;codecs=opus') ? 'audio/webm;codecs=opus' : '';
        recorder = new MediaRecorder(stream, mime ? { mimeType: mime } : undefined);
        recorder.ondataavailable = e => { if (e.data && e.data.size) chunks.push(e.data); };
        recorder.onstop = async () => {
          try {
            status.textContent = 'در حال تبدیل گفتار به متن به‌صورت آفلاین…';
            const blob = new Blob(chunks, { type: recorder.mimeType || 'audio/webm' });
            const arrayBuffer = await blob.arrayBuffer();
            // The desktop main process accepts WAV only. Decode recorded media
            // locally and encode mono 16 kHz PCM WAV before IPC.
            const audioContext = new (window.AudioContext || window.webkitAudioContext)();
            const decoded = await audioContext.decodeAudioData(arrayBuffer);
            const source = decoded.getChannelData(0);
            const rate = 16000;
            const ratio = decoded.sampleRate / rate;
            const length = Math.max(1, Math.floor(source.length / ratio));
            const pcm = new Int16Array(length);
            for (let i = 0; i < length; i++) {
              const sample = source[Math.min(source.length - 1, Math.floor(i * ratio))] || 0;
              pcm[i] = Math.max(-1, Math.min(1, sample)) < 0
                ? Math.max(-32768, Math.round(sample * 32768))
                : Math.min(32767, Math.round(sample * 32767));
            }
            const wav = new ArrayBuffer(44 + pcm.length * 2);
            const view = new DataView(wav);
            const write = (offset, value) => { for (let i = 0; i < value.length; i++) view.setUint8(offset + i, value.charCodeAt(i)); };
            write(0,'RIFF'); view.setUint32(4,36 + pcm.length * 2,true); write(8,'WAVE'); write(12,'fmt ');
            view.setUint32(16,16,true); view.setUint16(20,1,true); view.setUint16(22,1,true);
            view.setUint32(24,rate,true); view.setUint32(28,rate * 2,true); view.setUint16(32,2,true);
            view.setUint16(34,16,true); write(36,'data'); view.setUint32(40,pcm.length * 2,true);
            new Int16Array(wav,44).set(pcm);
            let binary = '';
            const bytes = new Uint8Array(wav);
            for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
            const result = await bridge.transcribeWav(btoa(binary));
            const transcript = (result && result.text || '').trim();
            output.textContent = transcript ? `متن تشخیص‌داده‌شده: ${transcript}` : 'متنی از صدا تشخیص داده نشد.';
            if (transcript) {
              const applied = applyTranscript(transcript);
              status.textContent = applied.applied.length
                ? `فیلدهای تکمیل‌شده: ${applied.applied.join('، ')}. لطفاً بررسی و سپس ذخیره کنید.`
                : 'متن تبدیل شد، اما فیلد مشخصی شناسایی نشد؛ متن را بررسی کنید.';
            } else status.textContent = 'تبدیل انجام شد؛ گفتار واضح‌تری ضبط کنید.';
            await audioContext.close();
          } catch (err) {
            status.textContent = `خطا در تبدیل صدا: ${err.message || err}`;
          } finally {
            if (stream) stream.getTracks().forEach(track => track.stop());
            stream = null;
            start.disabled = false;
            stop.disabled = true;
          }
        };
        recorder.start();
        start.disabled = true;
        stop.disabled = false;
        status.textContent = 'در حال ضبط… برای پایان، دکمه پایان ضبط را بزنید.';
      } catch (err) {
        status.textContent = `دسترسی به میکروفون برقرار نشد: ${err.message || err}`;
      }
    });

    stop.addEventListener('click', () => {
      if (recorder && recorder.state !== 'inactive') recorder.stop();
    });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', addVoicePanel);
  else addVoicePanel();
})();