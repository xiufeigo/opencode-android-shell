const MAX_CACHED=32;const collators=new Map();const UNAVAILABLE=2;function collatorFor(language){if(collators.has(language)){return collators.get(language);}
let collator=null;if(typeof Intl==='object'&&Intl!==null&&typeof Intl.Collator==='function'){try{collator=new Intl.Collator(language===''?undefined:language,{numeric:true,sensitivity:'accent',});}catch{collator=null;}}
if(collators.size>=MAX_CACHED){const oldest=collators.keys().next().value;collators.delete(oldest);}
collators.set(language,collator);return collator;}
export function compareNames(a,b,language){const collator=collatorFor(language);if(collator===null)return UNAVAILABLE;const order=collator.compare(a,b);return order<0?-1:order>0?1:0;}