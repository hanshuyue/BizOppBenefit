export interface ModelProvider {
  id: string
  name: string
  baseUrl: string
  aliases: string[]
  suggestedModels?: string[]
  hint?: string
}

export const modelProviders: ModelProvider[] = [
  {
    id: 'deepseek',
    name: 'DeepSeek',
    baseUrl: 'https://api.deepseek.com',
    aliases: ['deepseek', '深度求索'],
    suggestedModels: ['deepseek-chat', 'deepseek-reasoner'],
    hint: '官方接口兼容 OpenAI 协议，常用对话模型 deepseek-chat',
  },
  {
    id: 'openai',
    name: 'OpenAI',
    baseUrl: 'https://api.openai.com/v1',
    aliases: ['openai', 'chatgpt', 'gpt'],
    suggestedModels: ['gpt-4o-mini', 'gpt-4o', 'gpt-4.1-mini'],
    hint: 'OpenAI 官方接口，支持文本与图片视觉识别',
  },
  {
    id: 'qwen',
    name: '通义千问（百炼）',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    aliases: ['通义', '千问', 'qwen', '百炼', 'dashscope'],
    suggestedModels: ['qwen-plus', 'qwen-max', 'qwen-turbo', 'qwen-vl-max'],
    hint: '阿里云百炼兼容模式；视觉识图可选 qwen-vl-max',
  },
  {
    id: 'zhipu',
    name: '智谱清言（GLM）',
    baseUrl: 'https://open.bigmodel.cn/api/paas/v4',
    aliases: ['智谱', 'glm', 'zhipu', 'bigmodel'],
    suggestedModels: ['glm-4-plus', 'glm-4-air', 'glm-4v-plus'],
    hint: '智谱开放平台；视觉识图可选 glm-4v-plus',
  },
  {
    id: 'moonshot',
    name: '月之暗面（Kimi）',
    baseUrl: 'https://api.moonshot.cn/v1',
    aliases: ['kimi', 'moonshot', '月之暗面'],
    suggestedModels: ['moonshot-v1-8k', 'moonshot-v1-32k', 'kimi-latest'],
    hint: 'Moonshot 官方接口，长文本解析能力较好',
  },
  {
    id: 'volcengine',
    name: '火山方舟（豆包）',
    baseUrl: 'https://ark.cn-beijing.volces.com/api/v3',
    aliases: ['豆包', '火山', '方舟', 'doubao', 'volces', 'ark'],
    suggestedModels: [],
    hint: '模型名称请填写火山方舟控制台创建的推理接入点 ID（ep-...）或模型标识',
  },
  // Hosting platforms come after model families so reverse() prioritizes e.g. "硅基流动 DeepSeek" -> siliconflow.
  {
    id: 'siliconflow',
    name: '硅基流动',
    baseUrl: 'https://api.siliconflow.cn/v1',
    aliases: ['硅基', 'siliconflow'],
    suggestedModels: ['deepseek-ai/DeepSeek-V3', 'Qwen/Qwen2.5-72B-Instruct'],
    hint: '托管多款开源模型，建议点击“获取可选模型列表”搜索完整模型 ID',
  },
  {
    id: 'openrouter',
    name: 'OpenRouter',
    baseUrl: 'https://openrouter.ai/api/v1',
    aliases: ['openrouter'],
    suggestedModels: ['deepseek/deepseek-chat', 'openai/gpt-4o-mini'],
    hint: '聚合多家海外与开源模型接口',
  },
  {
    id: 'custom',
    name: '自定义兼容接口',
    baseUrl: '',
    aliases: [],
    suggestedModels: [],
    hint: '支持任意 HTTPS 的 OpenAI Chat Completions 兼容接口（可填根路径、/v1 或完整 /chat/completions）',
  },
]

export function modelOrigin(url: string): string {
  try { return new URL(url.trim()).origin } catch { return '' }
}

export function detectModelProvider(baseUrl: string, name = ''): string {
  if (baseUrl.trim()) return modelProviders.find(p => p.baseUrl && modelOrigin(p.baseUrl) === modelOrigin(baseUrl))?.id || 'custom'
  const text = name.toLowerCase()
  // Hosting platform names take precedence over a hosted model family, e.g. 硅基流动 DeepSeek.
  return [...modelProviders].reverse().find(p => p.aliases.some(alias => text.includes(alias)))?.id || 'custom'
}
