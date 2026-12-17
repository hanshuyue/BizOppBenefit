import type { App } from 'vue'
import {
  ElAlert, ElButton, ElCheckbox, ElCheckboxGroup, ElRadio, ElRadioGroup, ElDatePicker, ElDescriptions, ElDescriptionsItem, ElDialog,
  ElForm, ElFormItem, ElIcon, ElSwitch, ElInput, ElInputNumber, ElLoading, ElOption,
  ElPagination, ElRate, ElSelect, ElTable, ElTableColumn, ElTabPane, ElTabs, ElTag,
  ElTimeline, ElTimelineItem, provideGlobalConfig,
} from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'

export function installElementComponents(app: App): void {
  provideGlobalConfig({ locale: zhCn }, app, true)
  for (const component of [
    ElAlert, ElButton, ElCheckbox, ElCheckboxGroup, ElRadio, ElRadioGroup, ElDatePicker, ElDescriptions, ElDescriptionsItem, ElDialog,
    ElForm, ElFormItem, ElIcon, ElSwitch, ElInput, ElInputNumber, ElOption, ElPagination,
    ElRate, ElSelect, ElTable, ElTableColumn, ElTabPane, ElTabs, ElTag,
    ElTimeline, ElTimelineItem,
  ]) app.use(component)
  app.use(ElLoading)
}
