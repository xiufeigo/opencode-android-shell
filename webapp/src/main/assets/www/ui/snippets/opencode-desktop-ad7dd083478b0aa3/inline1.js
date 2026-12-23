let activeScan=null;async function supportsNativeQrDetector(){if(typeof window==='undefined'||typeof window.BarcodeDetector!=='function')return false;try{if(typeof window.BarcodeDetector.getSupportedFormats==='function'){const formats=await window.BarcodeDetector.getSupportedFormats();return Array.isArray(formats)&&formats.includes('qr_code');}
new window.BarcodeDetector({formats:['qr_code']});return true;}catch{return false;}}
function supportsCanvasFallback(){try{const canvas=document.createElement('canvas');canvas.width=1;canvas.height=1;return!!canvas.getContext('2d',{willReadFrequently:true});}catch{return false;}}
async function resolveQrDecoderKind(){if(await supportsNativeQrDetector())return'native';if(supportsCanvasFallback())return'software';return'none';}
export function cameraSupportCode(){if(typeof window==='undefined')return 0;if(!window.isSecureContext)return 1;if(!navigator.mediaDevices||typeof navigator.mediaDevices.getUserMedia!=='function'||typeof navigator.mediaDevices.enumerateDevices!=='function'){return 2;}
return 3;}
export function probeCamera(onDone){let settled=false;const finish=(ok)=>{if(settled)return;settled=true;try{onDone(!!ok);}catch{}};(async()=>{try{const decoderKind=await resolveQrDecoderKind();if(decoderKind==='none'){finish(false);return;}
let denied=false;if(navigator.permissions&&typeof navigator.permissions.query==='function'){try{const perm=await navigator.permissions.query({name:'camera'});denied=perm&&perm.state==='denied';}catch{}}
if(denied){finish(false);return;}
const devices=await navigator.mediaDevices.enumerateDevices();finish(Array.isArray(devices)&&devices.some((d)=>d&&d.kind==='videoinput'));}catch{finish(false);}})();}
export function stopCameraScanner(){if(!activeScan)return;const current=activeScan;activeScan=null;current.stopped=true;if(current.rvfcId!==null&&typeof current.video?.cancelVideoFrameCallback==='function'){try{current.video.cancelVideoFrameCallback(current.rvfcId);}catch{}}
current.rvfcId=null;if(current.timer!==null){clearTimeout(current.timer);current.timer=null;}
try{if(current.stream){for(const track of current.stream.getTracks())track.stop();}}catch{}
try{current.video?.remove();}catch{}}
export function startCameraScanner(hostEl,onNeedSoftware,decodeSoftware,onReady,onDetected,onCameraError,onDecodeError){stopCameraScanner();const session={stopped:false,stream:null,timer:null,rvfcId:null,video:null};activeScan=session;const failCamera=()=>{if(session.stopped)return;stopCameraScanner();onCameraError();};const failDecode=(stale=false)=>{if(session.stopped)return;stopCameraScanner();onDecodeError(!!stale);};(async()=>{const decoderKind=await resolveQrDecoderKind();if(session.stopped)return;if(decoderKind==='none'){failDecode();return;}
if(!hostEl||!navigator.mediaDevices||typeof navigator.mediaDevices.getUserMedia!=='function'){failCamera();return;}
let detector=null;let canvas=null;let ctx=null;if(decoderKind==='native'){try{detector=new window.BarcodeDetector({formats:['qr_code']});}catch{detector=null;}}
if(!detector){try{canvas=document.createElement('canvas');ctx=canvas.getContext('2d',{willReadFrequently:true});}catch{ctx=null;}
if(!ctx){failDecode();return;}
try{onNeedSoftware();}catch{}}
let stream=null;try{stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:{ideal:'environment'}},audio:false,});}catch{failCamera();return;}
if(session.stopped){for(const track of stream.getTracks())track.stop();return;}
session.stream=stream;const video=document.createElement('video');video.setAttribute('playsinline','');video.muted=true;video.autoplay=true;video.style.cssText='width:100%;height:100%;object-fit:cover;display:block;border-radius:10px;background:#000;';video.srcObject=stream;hostEl.replaceChildren(video);session.video=video;try{await video.play();}catch{failCamera();return;}
if(session.stopped){stopCameraScanner();return;}
onReady();if(session.stopped)return;const SCAN_INTERVAL_MS=100;let lastInvalid='';let lastInvalidAt=0;let lastScan=-Infinity;let lastPresented=null;let lastTime=null;const reportRaw=(raw)=>{if(session.stopped||typeof raw!=='string')return;const trimmed=raw.trim();if(!trimmed)return;const now=performance.now();if(trimmed===lastInvalid&&now-lastInvalidAt<1500)return;lastInvalid=trimmed;lastInvalidAt=now;onDetected(trimmed);};const scanFrame=async()=>{if(detector){const codes=await detector.detect(video);if(session.stopped)return true;reportRaw(codes?.[0]?.rawValue);return true;}
if(ctx&&canvas){const vw=video.videoWidth|0;const vh=video.videoHeight|0;if(vw>0&&vh>0){const scale=Math.min(1,480/Math.max(vw,vh));const w=Math.max(1,Math.round(vw*scale));const h=Math.max(1,Math.round(vh*scale));if(canvas.width!==w||canvas.height!==h){canvas.width=w;canvas.height=h;}
ctx.drawImage(video,0,0,w,h);const img=ctx.getImageData(0,0,w,h);const raw=decodeSoftware(w,h,new Uint8Array(img.data.buffer,img.data.byteOffset,img.data.byteLength));if(session.stopped)return true;if(typeof raw==='boolean'){failDecode(raw);return true;}
reportRaw(raw);return true;}}
return false;};if(typeof video.requestVideoFrameCallback==='function'){const onFrame=async(now,meta)=>{session.rvfcId=null;if(session.stopped)return;const ts=typeof now==='number'&&Number.isFinite(now)?now:performance.now();const ready=!video.paused&&!video.ended&&video.readyState>=2;const presented=meta&&typeof meta.presentedFrames==='number'&&Number.isFinite(meta.presentedFrames)
?meta.presentedFrames:null;const mediaTime=presented!==null
?null:meta&&Number.isFinite(meta.mediaTime)
?meta.mediaTime:Number.isFinite(video.currentTime)
?video.currentTime:null;const isDuplicate=presented!==null
?presented===lastPresented:mediaTime!==null&&mediaTime===lastTime;if(ready&&ts-lastScan>=SCAN_INTERVAL_MS&&!isDuplicate){try{if(await scanFrame()){lastScan=ts;if(presented!==null){lastPresented=presented;}else if(mediaTime!==null){lastTime=mediaTime;}}}catch{failDecode(false);}}
if(!session.stopped){session.rvfcId=video.requestVideoFrameCallback(onFrame);}};session.rvfcId=video.requestVideoFrameCallback(onFrame);}else{const onTick=async()=>{session.timer=null;if(session.stopped)return;const frameTime=Number.isFinite(video.currentTime)?video.currentTime:null;const ready=!video.paused&&!video.ended&&video.readyState>=2;const isDuplicate=frameTime!==null&&frameTime===lastTime;if(ready&&!isDuplicate){try{if(await scanFrame()){if(frameTime!==null){lastTime=frameTime;}}}catch{failDecode(false);}}
if(!session.stopped){session.timer=setTimeout(onTick,SCAN_INTERVAL_MS);}};session.timer=setTimeout(onTick,SCAN_INTERVAL_MS);}})();}