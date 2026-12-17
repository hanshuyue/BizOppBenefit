// 启动系统分享面板；不会直接向指定联系人发送。
export function shareReport(text) {
  return new Promise((resolve,reject)=>{
    // #ifdef APP-PLUS
    if(typeof plus==='undefined'||!plus.share){reject(new Error('系统分享不可用'));return}
    try{plus.share.sendWithSystem({type:'text',content:text},()=>resolve(),()=>reject(new Error('未能打开系统分享')))}catch(e){reject(new Error('未能打开系统分享'))}
    // #endif
    // #ifndef APP-PLUS
    reject(new Error('请在手机 App 中使用系统分享'))
    // #endif
  })
}
