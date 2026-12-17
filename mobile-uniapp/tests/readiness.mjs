// 不读取签名密钥，只检查本工程中可静态判断的准备状态。
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {resolve,dirname} from 'node:path'
const root=resolve(dirname(fileURLToPath(import.meta.url)),'..')
const read=p=>readFileSync(resolve(root,p),'utf8').replace(/^\uFEFF/,'')
const manifest=JSON.parse(read('manifest.json'))
const api=read('common/api.js'),speech=read('common/speech.js')
const checks=[]
const add=(ok,name,detail)=>checks.push({ok,name,detail})
add(!!manifest.appid && /^__UNI__[A-Za-z0-9]+$/.test(manifest.appid),'uni-app AppID','在 HBuilderX 中关联或申请真实的 AppID')
const base=api.match(/export\s+const\s+APP_API_BASE\s*=\s*(['"])(.*?)\1/)?.[2]||''
let https=false,local=false
try{const u=new URL(base);https=u.protocol==='https:' && !!u.hostname && !u.username && !u.password && /\/api\/?$/.test(u.pathname) && !u.search && !u.hash;local=['localhost','127.0.0.1','::1','[::1]'].includes(u.hostname)}catch{}
add(https&&!local,'App 接口地址','配置手机可访问的 HTTPS 地址，以 /api 结尾；证书和实际连通性仍需真机验证')
const privacy=manifest['app-plus']?.distribute?.ios?.privacyDescription||{}
for(const [key,label] of [['NSCameraUsageDescription','iOS 相机用途描述'],['NSPhotoLibraryUsageDescription','iOS 相册用途描述'],['NSMicrophoneUsageDescription','iOS 麦克风用途描述']])add(typeof privacy[key]==='string'&&privacy[key].trim().length>0,label,'在 manifest.json 中填写与实际使用一致的中文说明')
const enabled=/export\s+const\s+SPEECH_ENABLED\s*=\s*true\b/.test(speech)
if(enabled){const engine=speech.match(/export\s+const\s+SPEECH_ENGINE\s*=\s*(['"])(.*?)\1/)?.[2];add(!!engine && !!manifest['app-plus']?.modules?.Speech,'语音模块配置','配置 Speech 模块、引擎、服务商 SDK 和麦克风权限后重新打包')}
for(const x of checks)console.log((x.ok?'[已配置] ':'[待配置] ')+x.name+(x.ok?'':'：'+x.detail))
if(!enabled)console.log('[可选] 原生语音识别当前关闭；配置服务商及 Speech 模块后可启用')
console.log('本检查不验证网络连通性、证书、签名、HBuilderX 编译或真机功能。')
if(process.argv.includes('--strict') && checks.some(x=>!x.ok))process.exitCode=1
