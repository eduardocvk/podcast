const $ = selector => document.querySelector(selector);
const audio = $('audio'), play = $('#listen'), slider = $('input');
const id = new URL(location.href).searchParams.get('e');
const key = 'total-listen-' + id;
function time(n) {
  const s=Math.floor(n), m=Math.floor(s/60);
  const pad=x=>String(x).padStart(2,'0');
  return (m>=60 ? Math.floor(m/60)+':'+pad(m%60) : m)+':'+pad(s%60);
}
function status(text='',retry=false) {
  $('#status').textContent=text;
  $('#status').hidden=!text;
  $('#retry').hidden=!retry;
}
$('#retry').onclick=()=>location.reload();
async function open() {
  if (!/^[a-f0-9]{32}$/.test(id)) return status('El enlace está incompleto. Pide que te lo envíen de nuevo.');
  const result=await fetch('https://odbvjlvjgudvjklnnaym.supabase.co/functions/v1/podcast-episode-share?e='+id,{cache:'no-store'});
  if(result.status===404) return status('Este enlace ya no está disponible. Pide que te lo envíen de nuevo.');
  if(!result.ok) throw Error();
  const episode=await result.json();
  document.title=episode.title+' · Total Podcast';
  $('h1').textContent=episode.title;
  $('#show').textContent=episode.podcast;
  if(episode.artwork) {
    const art=$('#art');
    art.onerror=()=>art.hidden=true;
    art.src=episode.artwork;
    art.hidden=false;
  }
  $('article').hidden=false;
  status();
  let saved=NaN;
  try { const raw=localStorage.getItem(key); if(raw!==null) saved=Number(raw); } catch {}
  let suggested=episode.start;
  let resume=Number.isFinite(saved) && saved>=0 && saved!==suggested;
  let point=resume?saved:suggested;
  let started=false, lastWrite=-1;
  const length=()=>Number.isFinite(audio.duration) && audio.duration>0 ? audio.duration : episode.duration;
  function label() {
    const playing=!audio.paused;
    play.querySelector('path').setAttribute('d',playing?'M5 3h5v18H5zM14 3h5v18h-5z':'M5 3v18l15-9z');
    play.querySelector('span').textContent=playing?'Pausar':audio.ended?'Volver a escuchar':started?'Continuar':resume?'Seguir escuchando':'Escuchar';
    $('#from').textContent=!started && point ? (resume?'Continuar en ':'Desde ')+time(point)+(length()?' de '+time(length()):'') : length() ? 'Duración · '+time(length()) : '';
    $('#suggested').hidden=!suggested || (!started && !resume);
    $('#suggested').textContent='Volver a '+time(suggested);
    $('#begin').hidden=!started && !point;
  }
  function display() {
    const duration=length();
    slider.disabled=!duration;
    slider.max=duration || 0;
    if(!dragging) slider.value=audio.currentTime;
    $('#elapsed').textContent=time(audio.currentTime);
    $('#length').textContent=duration?time(duration):'';
  }
  function save(force=false) {
    const at=Math.floor(audio.currentTime);
    if(!started || audio.seeking || audio.ended || (!force && Math.abs(lastWrite-at)<3)) return;
    try { localStorage.setItem(key,String(at)); lastWrite=at; } catch {}
  }
  function seek(at) {
    audio.currentTime=Math.max(0,Math.min(length() || Infinity,at));
    display();
  }
  async function listen(at) {
    status();
    if(at!==undefined) { point=at; started=false; }
    try {
      const expected=started?0:point;
      if(!started) seek(point);
      await audio.play();
      if(expected>1 && audio.currentTime+1<expected && !audio.seeking) {
        audio.pause();
        status('Este audio no permite saltar al minuto indicado. Puedes escucharlo desde el principio.');
        $('#begin').hidden=false;
        label();
        return;
      }
      started=true;
      $('#transport').hidden=false;
      label(); display();
    } catch (error) {
      if(error.name!=='AbortError') status('No se pudo reproducir. Comprueba tu conexión e inténtalo de nuevo.',true);
    }
  }
  play.onclick=()=>audio.paused?listen(audio.ended?suggested:undefined):audio.pause();
  $('#begin').onclick=()=>listen(0);
  $('#suggested').onclick=()=>listen(suggested);
  $('#back').onclick=()=>seek(audio.currentTime-15);
  $('#next').onclick=()=>seek(audio.currentTime+15);
  let dragging=false;
  slider.oninput=()=>{ dragging=true; $('#elapsed').textContent=time(slider.value); };
  slider.onchange=()=>{ dragging=false; seek(Number(slider.value)); };
  slider.onpointercancel=()=>{ dragging=false; display(); };
  audio.onloadedmetadata=()=>{
    if(length() && suggested>=length()) { suggested=0; status('El punto recomendado queda fuera del episodio. Puedes escucharlo desde el principio.'); }
    if(length() && point>=length()) { point=suggested; resume=false; }
    if(!started) seek(point);
    label(); display();
  };
  audio.ontimeupdate=()=>{ display(); save(); };
  audio.onseeked=()=>save(true);
  audio.onpause=()=>{ label(); save(true); };
  audio.onplay=label;
  audio.onended=()=>{
    started=false;resume=false;point=suggested;
    try { localStorage.removeItem(key); } catch {}
    label();
  };
  audio.onerror=()=>status('No se ha podido abrir el audio. Comprueba la conexión o pide otro enlace.',true);
  window.addEventListener('pagehide',()=>save(true));
  document.addEventListener('visibilitychange',()=>{ if(document.hidden) save(true); });
  if('mediaSession' in navigator && window.MediaMetadata) navigator.mediaSession.metadata=new MediaMetadata({
    title:episode.title,artist:episode.podcast,artwork:episode.artwork?[{src:episode.artwork}]:[]
  });
  label();
  audio.src=episode.audio;
}
open().catch(()=>status('No se pudo abrir el episodio. Comprueba tu conexión.',true));
