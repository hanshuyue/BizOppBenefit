// #ifdef APP-PLUS
function nativePlus(){if(typeof plus==='undefined'||!plus.io||!plus.runtime)throw new Error('当前环境不支持本地文件');return plus}
// #endif
export function saveReportFile(text,format='txt'){return new Promise((resolve,reject)=>{
  if(!['txt','html'].includes(format)){reject(new Error('报告格式不支持'));return}
  // #ifndef APP-PLUS
  reject(new Error('请在手机 App 中保存文件'));return
  // #endif
  // #ifdef APP-PLUS
  let api;try{api=nativePlus()}catch(e){reject(e);return}
  const name='bizopp-report-'+Date.now()+'-'+Math.random().toString(36).slice(2,10)+'.'+format
  const failed=()=>reject(new Error('报告保存失败，请重试'))
  api.io.requestFileSystem(api.io.PRIVATE_DOC,fs=>fs.root.getFile(name,{create:true,exclusive:true},entry=>entry.createWriter(writer=>{writer.onerror=failed;writer.onwrite=()=>resolve({name,path:'_doc/'+name,createdAt:new Date().toISOString()});writer.write(text)},failed),failed),failed)
  // #endif
})}
export function openReportFile(path){
  // #ifdef APP-PLUS
  const api=nativePlus();api.runtime.openFile(path,{},()=>uni.showToast({title:'设备无法打开此文件',icon:'none'}));return
  // #endif
  // #ifndef APP-PLUS
  throw new Error('请在手机 App 中打开文件')
  // #endif
}
export function deleteReportFile(path){return new Promise((resolve,reject)=>{
  // #ifndef APP-PLUS
  reject(new Error('请在手机 App 中管理文件'));return
  // #endif
  // #ifdef APP-PLUS
  let api;try{api=nativePlus()}catch(e){reject(e);return}
  api.io.resolveLocalFileSystemURL(path,entry=>entry.remove(resolve,()=>reject(new Error('删除失败'))),()=>reject(new Error('文件不存在或无法访问')))
  // #endif
})}
