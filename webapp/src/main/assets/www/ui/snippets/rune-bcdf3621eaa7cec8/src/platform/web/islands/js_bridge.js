export const HOST_ATTR='data-rune-island-host';export const CANVAS_ATTR='data-rune-island-canvas';export const ISLAND_NAME_ATTR='data-rune-island';const ownedCanvases=new WeakMap();function hasAttr(el,name){if(typeof el.hasAttribute==='function')return el.hasAttribute(name);if(typeof el.getAttribute==='function')return el.getAttribute(name)!==null;return false;}
function setStyleProp(style,name,value){if(!style)return;if(typeof style.setProperty==='function'){style.setProperty(name,value);}else{style[name]=value;}}
export function createOwnedCanvas(container,name){if(!container||typeof container.appendChild!=='function'){throw new TypeError('rune island host element must be a DOM container element');}
if(container.isConnected===false){throw new Error('rune island host element is not connected to the document');}
if(ownedCanvases.has(container)||hasAttr(container,HOST_ATTR)){throw new Error('container element already hosts a mounted Rune island');}
const doc=container.ownerDocument??globalThis.document;if(!doc||typeof doc.createElement!=='function'){throw new Error('document is unavailable to create a Rune island canvas');}
const canvas=doc.createElement('canvas');if(typeof canvas.setAttribute==='function'){canvas.setAttribute(CANVAS_ATTR,'');if(typeof name==='string'&&name.length>0){canvas.setAttribute(ISLAND_NAME_ATTR,name);}}
setStyleProp(canvas.style,'display','block');setStyleProp(canvas.style,'width','100%');setStyleProp(canvas.style,'height','100%');const hostLabel=typeof name==='string'?name:'';container.setAttribute?.(HOST_ATTR,hostLabel);try{container.appendChild(canvas);}catch(err){container.removeAttribute?.(HOST_ATTR);throw err;}
ownedCanvases.set(container,canvas);return canvas;}
export function removeOwnedCanvas(container,canvas){if(canvas){try{if(typeof canvas.remove==='function'){canvas.remove();}else if(canvas.parentNode&&typeof canvas.parentNode.removeChild==='function'){canvas.parentNode.removeChild(canvas);}}catch{}}
if(container&&(!ownedCanvases.has(container)||ownedCanvases.get(container)===canvas)){ownedCanvases.delete(container);try{container.removeAttribute?.(HOST_ATTR);}catch{}}}
export function dispatchIslandEvent(element,eventType,detailJson){if(typeof eventType!=='string'||eventType.trim().length===0){throw new TypeError('island event type must not be empty');}
if(eventType.includes('\0')){throw new TypeError('island event type must not contain NUL bytes');}
const raw=typeof detailJson==='string'&&detailJson.trim().length>0?detailJson:'null';const detail=JSON.parse(raw);if(!element||typeof element.dispatchEvent!=='function'){return false;}
const EventCtor=element.ownerDocument?.defaultView?.CustomEvent??globalThis.CustomEvent;if(typeof EventCtor!=='function'){return false;}
const event=new EventCtor(eventType,{detail,bubbles:true,composed:true,cancelable:true,});try{return element.dispatchEvent(event)!==false&&!event.defaultPrevented;}catch(err){globalThis.console?.error?.(err);return false;}}