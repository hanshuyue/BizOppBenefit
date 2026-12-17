import { reactive, ref, watch, type Ref } from 'vue'

export function useSidebarExpansion(target: Readonly<Ref<string | undefined>>) {
  const expanded = ref(false)
  const openedModules = reactive(new Set<string>())

  // 导航和发布只展开目标路径，手动折叠一级菜单时保留其子菜单状态。
  watch(target, id => {
    if (!id) return
    expanded.value = true
    openedModules.add(id)
  }, { immediate: true })

  function toggleModule(id: string) {
    if (openedModules.has(id)) openedModules.delete(id)
    else openedModules.add(id)
  }

  return { expanded, openedModules, toggleModule }
}
