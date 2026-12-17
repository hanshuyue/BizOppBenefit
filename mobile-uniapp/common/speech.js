// 配置语音 SDK 后再启用；具体引擎需与 HBuilderX 的原生模块及服务商设置一致。
export const SPEECH_ENABLED = false
export const SPEECH_ENGINE = ''
export function startSpeech(onResult,onError){
  // #ifdef APP-PLUS
  if(!SPEECH_ENABLED || !SPEECH_ENGINE){onError('语音服务尚未配置，请使用输入法语音或手动输入');return false}
  if(typeof plus==='undefined'||!plus.speech){onError('当前安装包未包含语音模块，请使用输入法语音');return false}
  try{plus.speech.startRecognize({engine:SPEECH_ENGINE,lang:'zh-cn',continue:false},onResult,()=>onError('语音识别失败，请检查麦克风权限或使用输入法语音'));return true}catch(e){onError('无法启动语音识别，请使用输入法语音');return false}
  // #endif
  // #ifndef APP-PLUS
  onError('请使用输入法语音或手动输入');return false
  // #endif
}
export function stopSpeech(){
  // #ifdef APP-PLUS
  try{if(typeof plus!=='undefined' && plus.speech)plus.speech.stopRecognize()}catch(e){}
  // #endif
}
