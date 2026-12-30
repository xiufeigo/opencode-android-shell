function cancelQuiet(target){if(!target||typeof target.cancel!=='function')return;try{const p=target.cancel();if(p&&typeof p.catch==='function')p.catch(()=>{});}catch{}}
function releaseQuiet(reader){try{reader.releaseLock();}catch{}}
function isHtmlMime(headers){let raw;try{raw=headers.get('content-type');}catch{return false;}
if(raw===null)return false;const semi=raw.indexOf(';');const mime=(semi<0?raw:raw.slice(0,semi)).trim().toLowerCase();return mime==='text/html'||mime==='application/xhtml+xml';}
function exceedsDeclaredLength(headers,maxBytes){let raw;try{raw=headers.get('content-length');}catch{return false;}
if(raw===null)return false;const limit=BigInt(maxBytes);const parts=raw.split(',');for(let i=0;i<parts.length;i++){const s=parts[i].trim();if(!/^\+?[0-9]+$/.test(s))continue;const val=BigInt(s);if(val<=18446744073709551615n&&val>limit)return true;}
return false;}
async function readResponseBounded(response,maxBytes,controller){const signal=controller?controller.signal:undefined;if(signal&&signal.aborted){cancelQuiet(response.body);return null;}
const body=response.body;if(!body){let buf;try{buf=await response.arrayBuffer();}catch{return null;}
if((signal&&signal.aborted)||!(buf instanceof ArrayBuffer)||buf.byteLength>maxBytes)return null;return new Uint8Array(buf);}
let reader;try{reader=body.getReader();}catch{return null;}
const onAbort=()=>cancelQuiet(reader);if(signal)signal.addEventListener('abort',onAbort,{once:true});const chunks=[];let total=0;try{for(;;){if(signal&&signal.aborted)return null;const step=await reader.read();if(signal&&signal.aborted)return null;if(step&&step.done)break;const value=step?step.value:undefined;if(value===undefined||value===null)continue;if(!(value instanceof Uint8Array))throw new Error('non-bytes');const n=value.byteLength;if(n===0)continue;if(n>maxBytes-total){if(controller)controller.abort();throw new Error('overflow');}
total+=n;chunks.push(value);}}catch{if(!(signal&&signal.aborted))cancelQuiet(reader);return null;}finally{if(signal)signal.removeEventListener('abort',onAbort);releaseQuiet(reader);}
if(chunks.length===0)return new Uint8Array(0);if(chunks.length===1)return chunks[0];const out=new Uint8Array(total);let at=0;for(let i=0;i<chunks.length;i++){out.set(chunks[i],at);at+=chunks[i].byteLength;}
return out;}
export async function fetchWasmBytes(url,minBytes,maxBytes,controller){const signal=controller?controller.signal:undefined;if(signal&&signal.aborted)return null;const init=signal?{method:'GET',mode:'cors',signal}:{method:'GET',mode:'cors'};let response;try{response=await fetch(url,init);}catch{return null;}
if(signal&&signal.aborted){cancelQuiet(response.body);return null;}
if(!response.ok){cancelQuiet(response.body);return null;}
if(isHtmlMime(response.headers)||exceedsDeclaredLength(response.headers,maxBytes)){if(controller)controller.abort();cancelQuiet(response.body);return null;}
const bytes=await readResponseBounded(response,maxBytes,controller);if(!bytes||bytes.byteLength<minBytes||bytes.byteLength<4||bytes[0]!==0x00||bytes[1]!==0x61||bytes[2]!==0x73||bytes[3]!==0x6d)return null;return bytes;}
export async function compileWasmBytes(bytes){try{return await WebAssembly.compile(bytes);}catch{return null;}}
export function writeGuest(memory,ptr,src){const buf=memory.buffer;const p=ptr>>>0;const n=src.byteLength;if(p>buf.byteLength||n>buf.byteLength-p)return false;new Uint8Array(buf,p,n).set(src);return true;}
export function resolveOutPtr(memory,outPtrFn,len){let raw;try{raw=outPtrFn();}catch{return-1;}
if((raw|0)!==raw)return-1;const buf=memory.buffer;const p=raw>>>0;const n=len>>>0;return p>buf.byteLength||n>buf.byteLength-p?-1:p;}
export function readGuest(memory,ptr,dst){const buf=memory.buffer;const p=ptr>>>0;const n=dst.byteLength;if(p>buf.byteLength||n>buf.byteLength-p)return false;dst.set(new Uint8Array(buf,p,n));return true;}
export function call0I32(f){try{const n=f();return(n|0)===n?n:NaN;}catch{return NaN;}}
export function call1I32(f,a0){try{const n=f(a0);return(n|0)===n?n:NaN;}catch{return NaN;}}
export function call2I32(f,a0,a1){try{const n=f(a0,a1);return(n|0)===n?n:NaN;}catch{return NaN;}}
export function call3F64I32(f,a0,a1,a2){try{const n=f(a0,a1,a2);return(n|0)===n?n:NaN;}catch{return NaN;}}
export function callVoid0(f){try{f();return true;}catch{return false;}}
export function callVoid1(f,a0){try{f(a0);return true;}catch{return false;}}
export function callVoid2(f,a0,a1){try{f(a0,a1);return true;}catch{return false;}}
export function callVoid3(f,a0,a1,a2){try{f(a0,a1,a2);return true;}catch{return false;}}
export function callVoid4(f,a0,a1,a2,a3){try{f(a0,a1,a2,a3);return true;}catch{return false;}}