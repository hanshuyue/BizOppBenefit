// 打开文档需要可识别的扩展名；带随机名称的副本存放在应用私有目录。
const KEY='bizopp.temporaryDocuments'
const VALID=/^bizopp-open-\d+-[a-z0-9]+\.(pdf|doc|docx|xls|xlsx|ppt|pptx)$/
const types=['pdf','doc','docx','xls','xlsx','ppt','pptx']
function readNames(){try{const a=uni.getStorageSync(KEY);return Array.isArray(a)?a.filter(n=>typeof n==='string'&&VALID.test(n)):[]}catch(e){return []}}
export function prepareDocument(source,type){return new Promise((resolve,reject)=>{
 // #ifndef APP-PLUS
 reject(new Error('仅支持手机 App'));return
 // #endif
 // #ifdef APP-PLUS
 if(!types.includes(type)){reject(new Error('不支持的文档格式'));return}
 if(typeof plus==='undefined'||!plus.io){reject(new Error('本机文件服务不可用'));return}
 const name='bizopp-open-'+Date.now()+'-'+Math.random().toString(36).slice(2,10)+'.'+type
 const failed=()=>reject(new Error('无法准备文档，请检查设备存储'))
 plus.io.resolveLocalFileSystemURL(source,entry=>plus.io.requestFileSystem(plus.io.PRIVATE_DOC,fs=>entry.copyTo(fs.root,name,copy=>{
   try{uni.setStorageSync(KEY,[...readNames(),name])}catch(e){copy.remove(()=>{},()=>{});failed();return}
   resolve(copy.toLocalURL())
 },failed),failed),failed)
 // #endif
})}
export function clearOldDocuments(){
 // #ifdef APP-PLUS
 if(typeof plus==='undefined'||!plus.io)return
 const names=readNames();if(!names.length)return
 for(const name of names)plus.io.resolveLocalFileSystemURL('_doc/'+name,entry=>entry.remove(()=>{try{uni.setStorageSync(KEY,readNames().filter(x=>x!==name))}catch(e){}},()=>{}),()=>{})
 // #endif
}
