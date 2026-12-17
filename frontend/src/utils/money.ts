/** 金额在接口中使用元，界面中使用万元。 */
export function yuanToWan(value: number | null): number | null {
  return value == null ? null : value / 10000
}

export function wanToYuan(value: number | null): number | null {
  return value == null ? null : Math.round(value * 1000000) / 100
}
