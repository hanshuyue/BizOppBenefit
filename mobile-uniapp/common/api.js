import {prepareDocument} from './downloadFiles.js'
// 用户指定公网 HTTP 服务器；账号、密码及业务内容未经加密传输。
// H5 通过同源代理访问，App 使用此地址。
export const APP_API_BASE = 'http://192.0.2.1:3334/api'
// 仅在受信任的局域网临时调试时手动启用；正式构建不会使用该地址。
export const ENABLE_LAN_DEBUG = false
export const LAN_DEBUG_API_BASE = 'http://192.0.2.2:8082/api'
const KEY = 'bizopp.uni.token'
export const getToken = () => uni.getStorageSync(KEY) || ''
export const setToken = token => token ? uni.setStorageSync(KEY, token) : uni.removeStorageSync(KEY)
export function apiBase() {
  let base = APP_API_BASE.trim().replace(/\/+$/, '')
  // #ifdef APP-PLUS
  if (process.env.NODE_ENV === 'development' && ENABLE_LAN_DEBUG) {
    const debugBase = LAN_DEBUG_API_BASE.trim().replace(/\/+$/, '')
    const match = /^http:\/\/((?:\d{1,3}\.){3}\d{1,3})(?::(\d{1,5}))?\/api$/i.exec(debugBase)
    const parts = match ? match[1].split('.').map(Number) : []
    const privateIp = parts.length === 4 && parts.every(n => n <= 255) && (parts[0] === 10 || (parts[0] === 192 && parts[1] === 168) || (parts[0] === 172 && parts[1] >= 16 && parts[1] <= 31))
    if (!privateIp || (match[2] && (+match[2] < 1 || +match[2] > 65535))) throw new Error('局域网调试地址须使用内网 IPv4 并以 /api 结尾')
    base = debugBase
  }
  if (!(process.env.NODE_ENV === 'development' && ENABLE_LAN_DEBUG) && base !== 'http://192.0.2.1:3334/api' && !/^https:\/\/[a-z0-9.-]+(?::\d{1,5})?\/api$/i.test(base)) throw new Error('请检查手机接口地址配置')
  // #endif
  // #ifndef APP-PLUS
  return '/api'
  // #endif
  // #ifdef APP-PLUS
  // 切换后端时丢弃旧会话，避免把本地令牌发送到另一台服务器。
  const endpointKey = 'bizopp.uni.endpoint'
  if (uni.getStorageSync(endpointKey) !== base) { setToken(''); uni.setStorageSync(endpointKey, base) }
  return base
  // #endif
}
export function request(path, method = 'GET', data, dataType = 'json') {
  return new Promise((resolve, reject) => {
    let base
    try { base = apiBase() } catch (error) { reject({message:error.message}); return }
    const token=getToken()
    uni.request({
      url: base + path, method, data, dataType,
      header: token ? { Authorization: 'Bearer ' + token } : {},
      success(res) {
        if(token && token!==getToken() && path!=='/auth/login'){reject({stale:true,message:'旧会话请求已结束'});return}
        if (res.statusCode >= 200 && res.statusCode < 300) resolve(res.data)
        else { if (res.statusCode === 401 && path !== '/auth/login') { if(token !== getToken()){reject({stale:true,message:'旧会话请求已结束'});return} setToken('') } reject({ status: res.statusCode, message: res.data?.message || '请求失败' }) }
      },
      fail() { reject({ message: '网络连接失败，请检查服务地址和网络' }) }
    })
  })
}

export function requestForm(path, method, data) {
  const body = Object.keys(data).map(k => encodeURIComponent(k)+'='+encodeURIComponent(String(data[k] ?? ''))).join('&')
  return new Promise((resolve,reject)=>{
    let base; try { base=apiBase() } catch(e) { reject({message:e.message}); return }
    const token=getToken();uni.request({url:base+path,method,data:body,header:{'Content-Type':'application/x-www-form-urlencoded',...(token?{Authorization:'Bearer '+token}:{})},success(res){if(token && token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}if(res.statusCode>=200&&res.statusCode<300)resolve(res.data);else {if(res.statusCode===401){if(token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}setToken('')}reject({status:res.statusCode,message:res.data?.message||'请求失败'})}},fail(){reject({message:'网络连接失败'})}})
  })
}

// uni.uploadFile uses POST; the avatar endpoint accepts both POST and PUT.
export function uploadAvatar(filePath) {
  return new Promise((resolve,reject)=>{
    let base;try{base=apiBase()}catch(e){reject({message:e.message});return}
    const token=getToken();uni.uploadFile({url:base+'/auth/avatar',filePath,name:'file',header:token?{Authorization:'Bearer '+token}:{},success(res){if(token && token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}if(res.statusCode>=200&&res.statusCode<300)resolve();else{if(res.statusCode===401){if(token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}setToken('')}reject({status:res.statusCode,message:'头像上传失败，请检查图片格式和大小'})}},fail(){reject({message:'上传结果未确认，请刷新头像后核对'})}})
  })
}
// App downloads remain in temporary storage; openDocument may offer sharing or saving.
export function openRemoteFile(path, kind) {
  return new Promise((resolve,reject)=>{
    // #ifndef APP-PLUS
    reject({message:'请在手机 App 中打开文件'}); return
    // #endif
    // #ifdef APP-PLUS
    let base;try{base=apiBase()}catch(e){reject({message:e.message});return}
    const token=getToken();uni.downloadFile({url:base+path,header:token?{Authorization:'Bearer '+token}:{},success(res){
      if(token && token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}
      if(res.statusCode===401){if(token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}setToken('');reject({status:401});return}
      if(res.statusCode<200||res.statusCode>=300){reject({status:res.statusCode,message:res.statusCode===404?'文件不存在或暂无附件':res.statusCode===422?'此附件无法预览，请尝试打开原文件':'下载失败，请检查权限或网络'});return}
      if(kind==='image')uni.previewImage({urls:[res.tempFilePath],current:res.tempFilePath,success:resolve,fail:()=>reject({message:'图片无法打开'})})
      else prepareDocument(res.tempFilePath,kind).then(filePath=>{if(token && token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}uni.openDocument({filePath,fileType:kind,showMenu:true,success:resolve,fail:()=>reject({message:'文件已下载，但设备无法打开该格式'})})}).catch(e=>reject({message:e.message||'无法准备文档'}))
    },fail(){reject({message:'下载失败，请检查网络'})}})
    // #endif
  })
}
export function uploadSolution(path, filePath, data) {
  return new Promise((resolve,reject)=>{
    let base;try{base=apiBase()}catch(e){reject({message:e.message});return}
    const formData={mobileImage:'true'};for(const k of Object.keys(data))formData[k]=String(data[k]??'')
    const token=getToken();uni.uploadFile({url:base+path,filePath,name:'file',formData,header:token?{Authorization:'Bearer '+token}:{},success(res){if(token && token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}if(res.statusCode>=200&&res.statusCode<300)resolve(res.data);else{if(res.statusCode===401){if(token!==getToken()){reject({stale:true,message:'旧会话请求已结束'});return}setToken('')}reject({status:res.statusCode,message:res.statusCode===413?'文件超过服务器上传大小限制':'上传失败，请检查附件及权限'})}},fail(){reject({message:'保存结果未确认，请刷新列表核对'})}})
  })
}

