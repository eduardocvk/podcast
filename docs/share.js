const endpoint = 'https://odbvjlvjgudvjklnnaym.supabase.co/functions/v1/podcast-episode-share';
const base = 'https://eduardocvk.github.io/podcast/escuchar/?e=';
export function startTime(minutes,seconds,duration) {
  if (!/^\d{1,4}$/.test(minutes) || !/^\d{1,2}$/.test(seconds) || +seconds>59) return null;
  const start = +minutes*60 + Number(seconds);
  return start<=359999 && (!duration || start<duration) ? start : null;
}
export function shareData(e,start,duration) {
  return {title:e.title,podcast:e.podcast,audio:e.audio,artwork:e.artwork || e.showArtwork || '',duration,start};
}
function node(tag,text='') {
  const item=document.createElement(tag);
  item.textContent=text;
  return item;
}

export function shareDialog(episode,point,duration,openDialog,clock) {
  const form=node('div');
  form.className='share-episode';
  const fields=node('div'), shortcuts=node('div'), actions=node('div'), status=node('p');
  status.setAttribute('role','status');
  const storage='podcast-episode-links-v1:'+episode.audio;
  const links=()=>JSON.parse(localStorage.getItem(storage) || '{}');
  function button(parent,title,fn) {
    const b=node('button',title);
    b.type='button';
    b.onclick=fn;
    parent.append(b);
    return b;
  }
  function field(name,max) {
    const label=node('label',name);
    const input=node('input');
    input.type='number'; input.inputMode='numeric'; input.min='0'; input.max=max; input.required=true;
    input.oninput=refresh;
    label.append(input);
    fields.append(label);
    return input;
  }
  const minutes=field('Minutos',5999), seconds=field('Segundos',59);
  function set(at) {
    minutes.value=Math.floor(at/60);
    seconds.value=at%60;
    refresh();
  }
  button(shortcuts,'Inicio',()=>set(0));
  if(point) button(shortcuts,'Desde '+clock(point),()=>set(point));
  form.append(node('strong',episode.title),node('p',duration?'Duración · '+clock(duration):'Empezar en'),fields,shortcuts,actions,status);
  async function change(start,previous) {
    const owner=previous?.owner || crypto.randomUUID();
    for(const input of form.querySelectorAll('input,button')) input.disabled=true;
    status.textContent=previous?'Desactivando…':'Creando enlace…';
    try {
      const result=await fetch(endpoint+(previous?'?e='+previous.id:''),{
        method:previous?'DELETE':'POST',
        headers:{'Content-Type':'application/json','X-Link-Owner':owner},
        body:previous?undefined:JSON.stringify(shareData(episode,start,duration))
      });
      const data=await result.json();
      if(!result.ok) throw Error(data.error || 'No se pudo gestionar el enlace.');
      const current=links();
      if(previous) delete current[start];
      else current[start]={id:data.id,owner};
      localStorage.setItem(storage,JSON.stringify(current));
      refresh();
      if(previous) status.textContent='Enlace desactivado.';
    } catch (error) {
      status.textContent=error.message;
    } finally {
      for(const input of form.querySelectorAll('input,button')) input.disabled=false;
    }
  }
  function refresh() {
    actions.replaceChildren();
    status.textContent='';
    const start=startTime(minutes.value,seconds.value,duration);
    const saved=links();
    const item=saved[start];
    if(start===null) status.textContent='Elige un momento anterior al final, con segundos entre 0 y 59.';
    else if (!item) {
      actions.append(node('small','Solo para audios públicos. Cualquier persona con el enlace podrá escuchar este episodio.'));
      button(actions,'Crear enlace desde '+clock(start),()=>change(start));
    } else {
      const url=base+item.id;
      const text=episode.title+' · '+episode.podcast+'\nEscuchar desde '+clock(start);
      const input=node('input');
      input.readOnly=true; input.value=url; input.setAttribute('aria-label','Enlace al episodio');
      input.onclick=()=>input.select();
      actions.append(input);
      button(actions,'WhatsApp',()=>window.open('https://wa.me/?text='+encodeURIComponent(text+'\n'+url),'_blank','noopener,noreferrer'));
      button(actions,'Copiar enlace',async()=>{
        try { await navigator.clipboard.writeText(url); status.textContent='Enlace copiado.'; }
        catch { input.select();status.textContent='Copia el enlace seleccionado.'; }
      });
      if(navigator.share) button(actions,'Compartir',async()=>{
        try { await navigator.share({text,url}); } catch(error) { if(error.name!=='AbortError') status.textContent='Prueba a copiar el enlace.'; }
      });
      button(actions,'Desactivar enlace',()=>{if(confirm('¿Desactivar este enlace para quienes lo hayan recibido?')) change(start,item);}).className='danger';
    }
    const others=Object.keys(saved).map(Number).filter(x=>x!==start);
    if(others.length) actions.append(node('small','Otros enlaces de este episodio'));
    for(const at of others) button(actions,'Desde '+clock(at),()=>set(at)).className='quiet';
  }
  set(point);
  openDialog('Compartir episodio',[form]);
}
