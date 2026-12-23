const surfaces=new Map();let installedLookup=null;function ensureGlobalNamespace(){if(installedLookup)return;installedLookup=(id)=>{if(typeof id!=='string'||id.length===0){throw new Error('rune.surface(id): id must be a non-empty string');}
const entry=surfaces.get(id);if(!entry){throw new Error(`rune.surface("${id}"): surface is not registered`);}
return{push(frame){const live=surfaces.get(id);if(!live||live!==entry){throw new Error(`rune.surface("${id}"): surface handle was unregistered`);}
const err=live.onPush(frame);if(typeof err==='string'&&err.length>0){throw new Error(err);}},clear(){const live=surfaces.get(id);if(!live||live!==entry){throw new Error(`rune.surface("${id}"): surface handle was unregistered`);}
live.onClear();},};};try{if(!globalThis.rune||typeof globalThis.rune!=='object'){globalThis.rune={};}
globalThis.rune.surface=installedLookup;}catch{}}
function cleanupGlobalNamespaceIfEmpty(){if(surfaces.size!==0||!installedLookup)return;try{if(globalThis.rune&&globalThis.rune.surface===installedLookup){delete globalThis.rune.surface;}}catch{}
installedLookup=null;}
export function installSurface(id,onPush,onClear){ensureGlobalNamespace();const entry={onPush,onClear};surfaces.set(id,entry);let disposed=false;return()=>{if(disposed)return;disposed=true;if(surfaces.get(id)===entry){surfaces.delete(id);}
cleanupGlobalNamespaceIfEmpty();};}