import { onBeforeUnmount, ref } from 'vue'

export type FormToastKind = 'info' | 'success' | 'warn' | 'error'

/**
 * 表单模块内的轻提示。
 *
 * 用法：`const { toastText, toastKind, show } = useFormToast()`，
 * 模板里放 `<FormToast :text="toastText" :kind="toastKind" />`，
 * 校验失败/操作完成时调 `show('请先选择模板', 'warn')`。
 */
export function useFormToast(duration = 2600) {
  const toastText = ref('')
  const toastKind = ref<FormToastKind>('info')
  let timer: number | undefined

  function hide(): void {
    toastText.value = ''
    if (timer !== undefined) {
      window.clearTimeout(timer)
      timer = undefined
    }
  }

  function show(text: string, kind: FormToastKind = 'info', ms = duration): void {
    hide()
    toastText.value = text
    toastKind.value = kind
    if (!text) return
    timer = window.setTimeout(() => {
      toastText.value = ''
      timer = undefined
    }, ms)
  }

  onBeforeUnmount(() => {
    if (timer !== undefined) window.clearTimeout(timer)
  })

  return { toastText, toastKind, show, hide }
}