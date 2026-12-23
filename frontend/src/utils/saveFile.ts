/**
 * 文件保存工具。
 *
 * 优先使用 File System Access API（`showSaveFilePicker`）弹出系统「另存为」对话框，
 * 让用户自己选择保存路径；浏览器不支持或拒绝授权时，回退到 `<a download>` 默认下载。
 *
 * 注意：`showSaveFilePicker` 必须在用户点击的同一轮事件里同步发起，
 * 不能先 `await` 网络请求再调用，否则会丢失用户激活（User Activation）而被拦截。
 */

interface SaveFilePickerType {
  description?: string
  accept: Record<string, string[]>
}

interface SaveFilePickerOptions {
  suggestedName?: string
  types?: SaveFilePickerType[]
}

interface FileSystemWritableLike {
  write(data: Blob): Promise<void>
  close(): Promise<void>
}

interface FileSystemFileHandleLike {
  name?: string
  createWritable(): Promise<FileSystemWritableLike>
}

type SaveFilePicker = (options: SaveFilePickerOptions) => Promise<FileSystemFileHandleLike>

export type SaveResult = 'saved' | 'cancelled' | 'fallback'

function pickerOf(windowRef: Window): SaveFilePicker | undefined {
  return (windowRef as unknown as { showSaveFilePicker?: SaveFilePicker }).showSaveFilePicker
}

/** 用 `<a download>` 触发浏览器默认下载。 */
export function saveBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = filename
  document.body.appendChild(anchor)
  anchor.click()
  anchor.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 5000)
}

/**
 * 弹出「另存为」对话框并写入文件内容。
 *
 * @param blobPromise  文件内容的 Promise（弹框确认后才 await，保证用户激活不被消耗）
 * @param filename     建议文件名
 * @param description  文件类型说明（对话框里的类型名）
 * @param mime         文件 MIME 类型
 * @param extension    扩展名，如 `.xlsx`
 */
export async function saveBlobAs(
  blobPromise: Promise<Blob>,
  filename: string,
  description: string,
  mime: string,
  extension: string,
): Promise<SaveResult> {
  let handle: FileSystemFileHandleLike | null = null
  const picker = pickerOf(window)
  if (typeof picker === 'function') {
    try {
      // 先弹框：这一步同步发生在点击事件里，保留浏览器用户激活
      handle = await picker.call(window, {
        suggestedName: filename,
        types: [{ description, accept: { [mime]: [extension] } }],
      })
    } catch (error) {
      if ((error as DOMException | undefined)?.name === 'AbortError') return 'cancelled'
      // SecurityError / NotAllowedError / TypeError：当前环境不允许弹框，稍后回退默认下载
      handle = null
    }
  }

  const blob = await blobPromise
  if (handle) {
    const writable = await handle.createWritable()
    await writable.write(blob)
    await writable.close()
    return 'saved'
  }

  saveBlob(blob, filename)
  return 'fallback'
}