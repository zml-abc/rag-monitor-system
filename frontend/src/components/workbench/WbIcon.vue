<script setup lang="ts">
withDefaults(defineProps<{ name: string; size?: number; weight?: number }>(), {
  size: 16,
  weight: 1.35,
})

/** 工作台外观所用的一组线性图标（与 DSH「液体玻璃工作台」一致）。 */
const ICONS: Record<string, string> = {
  brand:
    '<path d="M12 3v18M3 12h18M5.5 5.5l13 13M18.5 5.5l-13 13"/>'
    + '<circle cx="12" cy="12" r="3.2" fill="rgba(230,214,178,.35)" stroke="none"/>',
  tasks: '<rect x="4" y="3.8" width="16" height="16.4" rx="3"/><path d="m7.5 12 2.2 2.2 4.8-5"/>',
  form: '<rect x="4" y="3.5" width="16" height="17" rx="2.5"/><path d="M8 8h8M8 12h8M8 16h4"/>',
  monitor: '<path d="M3.5 12h3.2l2-5.2 3.1 10.4 2.2-7 1.7 3.8h4.8"/>',
  bot:
    '<rect x="4.2" y="7.2" width="15.6" height="11.6" rx="3.4"/>'
    + '<path d="M12 7.2V4.4"/><circle cx="12" cy="3.5" r="1.1"/>'
    + '<circle cx="9.1" cy="12.6" r="1.05" fill="currentColor" stroke="none"/>'
    + '<circle cx="14.9" cy="12.6" r="1.05" fill="currentColor" stroke="none"/>'
    + '<path d="M9.2 15.6h5.6M2.6 11.2v3.6M21.4 11.2v3.6"/>',
  refresh:
    '<path d="M20 11.2a8 8 0 0 0-14.5-3.1L4 10.3"/><path d="M4 5.4v4.9h4.9"/>'
    + '<path d="M4 12.8a8 8 0 0 0 14.5 3.1L20 13.7"/><path d="M20 18.6v-4.9h-4.9"/>',
  tools:
    '<path d="M14.5 6.5a4 4 0 0 0-5.4 5.4L3.8 17.2a1.9 1.9 0 0 0 2.7 2.7l5.3-5.3a4 4 0 0 0 5.4-5.4l-2.5 2.5-2.7-2.7 2.5-2.5Z"/>',
  clock: '<circle cx="12" cy="12" r="8.3"/><path d="M12 7.5v5l3.2 1.8"/>',
  moon:
    '<circle cx="12" cy="12" r="4.2"/>'
    + '<path d="M12 2.8v2.2M12 19v2.2M21.2 12H19M5 12H2.8M18.5 5.5l-1.6 1.6M7.1 16.9l-1.6 1.6M18.5 18.5l-1.6-1.6M7.1 7.1 5.5 5.5"/>',
  motion:
    '<path d="M3.5 9c2.6-3.2 5.2-3.2 7.8 0s5.2 3.2 7.8 0M3.5 15c2.6-3.2 5.2-3.2 7.8 0s5.2 3.2 7.8 0"/>',
  search: '<circle cx="10.8" cy="10.8" r="6.3"/><path d="m16 16 4.4 4.4"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  arrow: '<path d="M5 12h14m-5-5 5 5-5 5"/>',
  back: '<path d="M19 12H5m5-5-5 5 5 5"/>',
  check: '<path d="m5 12.5 4.5 4.5L19 7"/>',
  grid:
    '<rect x="4" y="3.5" width="7" height="7.5" rx="1.6"/>'
    + '<rect x="13" y="3.5" width="7" height="7.5" rx="1.6"/>'
    + '<rect x="4" y="13" width="7" height="7.5" rx="1.6"/>'
    + '<rect x="13" y="13" width="7" height="7.5" rx="1.6"/>',
  spark:
    '<circle cx="12" cy="12" r="4"/>'
    + '<path d="M12 3v2M12 19v2M21 12h-2M5 12H3M18.4 5.6l-1.4 1.4M7 17l-1.4 1.4M18.4 18.4 17 17M7 7 5.6 5.6"/>',
  inbox: '<path d="M4 5.5h16v13H4z"/><path d="M4 13h4l1.6 2.4h4.8L16 13h4"/>',
  calendar: '<rect x="3.8" y="5" width="16.4" height="15" rx="2.6"/><path d="M3.8 9.5h16.4M8 3.5v3M16 3.5v3"/>',
  text: '<path d="M4 19 9.5 5 15 19M6.4 14.2h6.2"/><path d="M17 10.5v8.5"/>',
  upload: '<path d="M12 16V4m-4 4 4-4 4 4"/><path d="M4 15v4.5h16V15"/>',
  download: '<path d="M12 4v12m-4-4 4 4 4-4"/><path d="M4 15v4.5h16V15"/>',
  file: '<path d="M6 3.5h7l5 5v12H6z"/><path d="M13 3.5v5h5"/>',
  copy: '<rect x="8" y="8" width="11" height="12" rx="2"/><path d="M5 16H4V4h11v1"/>',
  trash: '<path d="M5 7h14M9 7V4.5h6V7M7 7l1 13h8l1-13"/><path d="M10 11v5M14 11v5"/>',
  pen: '<path d="m4 20 4.5-1 10-10-3.5-3.5-10 10z"/><path d="m13 7 3.5 3.5"/>',
  undo: '<path d="M9 7 4 12l5 5"/><path d="M4 12h9a6 6 0 0 1 6 6v1"/>',
  image: '<rect x="4" y="5" width="16" height="14" rx="2"/><circle cx="9" cy="10" r="1.4"/><path d="m5 17 4.5-4 3 2.5 3-3L20 17"/>',
  eye: '<path d="M2.5 12s3.5-6 9.5-6 9.5 6 9.5 6-3.5 6-9.5 6-9.5-6-9.5-6Z"/><circle cx="12" cy="12" r="2.8"/>',
  'eye-off': '<path d="m3 3 18 18"/><path d="M10.6 6.2A10.9 10.9 0 0 1 12 6c6 0 9.5 6 9.5 6a17.4 17.4 0 0 1-3.2 3.7M6.4 6.7A17.5 17.5 0 0 0 2.5 12s3.5 6 9.5 6c1.6 0 3-.4 4.3-1.1"/><path d="M9.9 9.9a3 3 0 0 0 4.2 4.2"/>',
}
</script>

<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    :stroke-width="weight"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
    focusable="false"
    v-html="ICONS[name] || ICONS.spark"
  />
</template>
