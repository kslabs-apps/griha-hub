package com.ks.streamflix.plugins.web

import com.ks.streamflix.api.ApiV1

/** The server's refusals the player shows, as a script's object, in the page's language. */
fun playerMessages(text: (key: String) -> String): String =
    listOf("transcode.error.busy", "transcode.error.noFfmpeg", "transcode.error.failed")
        .joinToString(",", "{", "}") { "'$it':" + ApiV1.json.encodeToString(kotlinx.serialization.serializer<String>(), text(it)) }

/**
 * The script of a watch page: it fills the page's `<video data-src>`, `#unsupported` and `#plot`
 * for item [id], with [messages] from [playerMessages]. [csrf]: a page whose changes must carry a
 * header ([name] to value), as on the browser listener (specs/browser-remote.md); the value must be
 * safe inside a script's quotes.
 */
fun playerScript(id: Long, messages: String, csrf: Pair<String, String>? = null): String = buildString {
    val header = csrf?.let { ",'${it.first}':'${it.second}'" }.orEmpty()
    val remove = csrf?.let { ",headers:{'${it.first}':'${it.second}'}" }.orEmpty()
    append("(async()=>{const id=$id,v=document.querySelector('video'),so=document.getElementById('start-over');")
    // G1: Read saved progress BEFORE playback starts. If unreadable, never save anything in this page.
    append("let readOk=false,savedPosMs=0,serverDurMs=0,applied=false,isMp4=false,mp4Base='',mp4ReqSec=0,mp4Offset=0,playedMs=0,lastTime=null,lastSent=0;")
    append("try{const wr=await fetch('/api/v1/plugins/watch-state/items/'+id,{cache:'no-store'});")
    append("if(wr.ok){readOk=true;const wp=await wr.json();if(wp&&wp.durationMs>0)serverDurMs=wp.durationMs;")
    append("if(wp&&!wp.watched&&wp.positionMs>0)savedPosMs=wp.positionMs}}catch(_){}")
    // Save progress ONLY after saved position was applied AND >= 10 s were actually played in this page.
    append("const saveProg=(keep,ended)=>{if(!readOk||!applied||playedMs<10000)return;")
    append("const durMs=serverDurMs>0?serverDurMs:(isFinite(v.duration)&&v.duration>0?Math.round(v.duration*1000):0);")
    append("const posSec=isMp4?(mp4Offset+v.currentTime):v.currentTime;")
    append("const posMs=ended&&durMs>0?durMs:Math.round(posSec*1000);if(durMs<=0||posMs<=0)return;")
    append("fetch('/api/v1/plugins/watch-state/items/'+id,{method:'PUT',keepalive:!!keep,headers:{'Content-Type':'application/json'$header},")
    append("body:JSON.stringify({positionMs:Math.min(posMs,durMs),durationMs:durMs})}).catch(()=>{})};")
    append("const applyStart=()=>{if(applied)return;")
    append("if(isMp4){mp4Offset=(mp4ReqSec>0&&v.currentTime<mp4ReqSec*0.5)?mp4ReqSec:0}")
    append("else if(savedPosMs>0){v.currentTime=savedPosMs/1000}")
    append("lastTime=v.currentTime;applied=true};")
    append("v.addEventListener('timeupdate',()=>{if(!applied){if(!isMp4||v.readyState>=2)applyStart();return}if(!v.paused){")
    append("const dt=lastTime===null?0:(v.currentTime-lastTime);if(dt>0&&dt<=2.5)playedMs+=dt*1000;lastTime=v.currentTime;")
    append("const n=Date.now();if(readOk&&playedMs>=10000&&n-lastSent>=15000){lastSent=n;saveProg(false,false)}}else{lastTime=v.currentTime}});")
    append("v.addEventListener('pause',()=>{lastSent=Date.now();saveProg(false,false)});")
    append("v.addEventListener('ended',()=>{lastSent=Date.now();saveProg(false,true)});")
    append("addEventListener('pagehide',()=>saveProg(true,false));")
    append("if(so){if(savedPosMs>0)so.hidden=false;so.addEventListener('click',()=>{savedPosMs=0;playedMs=0;so.hidden=true;")
    append("if(isMp4&&mp4Base){mp4ReqSec=0;mp4Offset=0;applied=false;lastTime=null;v.addEventListener('loadeddata',applyStart,{once:true});v.src=mp4Base+'?at=0'}")
    append("else{v.currentTime=0;applied=true;lastTime=0}v.play().catch(()=>{})})}")
    // What this browser plays, for the transcode plugin's decision; without the plugin, the file as it is.
    append("const c=t=>v.canPlayType(t)!=='';const p={containers:['mp4','m4v'].concat(c('video/webm')?['webm']:[]),")
    append("videoCodecs:[['h264','video/mp4; codecs=\"avc1.640028\"'],['hevc','video/mp4; codecs=\"hvc1.1.6.L93.B0\"'],['vp9','video/webm; codecs=\"vp9\"'],['av1','video/mp4; codecs=\"av01.0.05M.08\"']].filter(x=>c(x[1])).map(x=>x[0]),")
    append("audioCodecs:[['aac','audio/mp4; codecs=\"mp4a.40.2\"'],['mp3','audio/mpeg'],['opus','audio/webm; codecs=\"opus\"'],['flac','audio/flac'],['ac3','audio/mp4; codecs=\"ac-3\"'],['eac3','audio/mp4; codecs=\"ec-3\"']].filter(x=>c(x[1])).map(x=>x[0]),")
    append("maxHeight:Math.round(screen.height*devicePixelRatio)};let sid=null;")
    // The server's refusals, in the page's language.
    append("const msgs=").append(messages.replace("</", "<\\/")).append(";")
    append("try{const r=await fetch('/api/v1/plugins/transcode/items/'+id+'/playback',{method:'POST',headers:{'Content-Type':'application/json'$header},body:JSON.stringify({profile:p,startMs:savedPosMs})});")
    append("if(r.ok){const d=await r.json();sid=d.sessionId;if(d.durationMs>0)serverDurMs=d.durationMs;")
    append("if(d.method==='direct'||c('application/vnd.apple.mpegurl')){v.src=d.path;if(d.method!=='direct'&&d.startMs>0)savedPosMs=d.startMs;")
    append("v.addEventListener('loadedmetadata',applyStart,{once:true});if(v.readyState>=1)applyStart()}else{")
    append("isMp4=true;mp4Base=d.path.replace('index.m3u8','stream.mp4');mp4ReqSec=(d.startMs>0?d.startMs:savedPosMs)/1000;mp4Offset=0;")
    append("v.src=mp4Base+'?at='+mp4ReqSec;v.addEventListener('loadeddata',applyStart,{once:true});if(v.readyState>=2)applyStart();")
    append("v.addEventListener('seeking',()=>{const t=v.currentTime,b=v.buffered;for(let i=0;i<b.length;i++)if(t>=b.start(i)&&t<=b.end(i))return;")
    append("const target=mp4Offset+t;mp4ReqSec=target;mp4Offset=0;applied=false;lastTime=null;v.addEventListener('loadeddata',applyStart,{once:true});v.src=mp4Base+'?at='+target;v.play().catch(()=>{})})}}")
    append("else if(r.status===404){v.src=v.dataset.src;v.addEventListener('loadedmetadata',applyStart,{once:true});if(v.readyState>=1)applyStart()}")
    append("else{const e=await r.json().catch(()=>({}));const u=document.getElementById('unsupported');u.textContent=(msgs[e.code]||u.textContent);u.hidden=false}}")
    append("catch(e){v.src=v.dataset.src;v.addEventListener('loadedmetadata',applyStart,{once:true});if(v.readyState>=1)applyStart()}")
    append("addEventListener('pagehide',()=>{if(sid)fetch('/api/v1/plugins/transcode/sessions/'+sid,{method:'DELETE',keepalive:true$remove})});")
    // G2: Fallback authoritative duration from media-info if neither watch-state nor transcode provided it.
    append("if(serverDurMs<=0){try{const mi=await fetch('/api/v1/plugins/media-info/items/'+id);if(mi.ok){const j=await mi.json();if(j.durationMs>0)serverDurMs=j.durationMs}}catch(_){}}")
    append("try{const d=await (await fetch('/api/v1/items/'+id+'/details')).json();if(d.plot)document.getElementById('plot').textContent=d.plot}catch(e){}")
    append("try{const r=await fetch('/api/v1/plugins/subtitles/items/'+id);if(r.ok){(await r.json()).tracks.forEach((t,i)=>{const e=document.createElement('track');")
    append("e.kind='subtitles';e.label=t.label;if(t.language)e.srclang=t.language;e.src=t.path;if(t.default)e.default=true;v.appendChild(e)})}}catch(e){}})()")
}
