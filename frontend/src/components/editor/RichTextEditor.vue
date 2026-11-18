<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { message } from 'ant-design-vue'
import { EditorContent, useEditor } from '@tiptap/vue-3'
import StarterKit from '@tiptap/starter-kit'
import Image from '@tiptap/extension-image'
import Placeholder from '@tiptap/extension-placeholder'
import { Table } from '@tiptap/extension-table'
import { TableRow } from '@tiptap/extension-table-row'
import { TableHeader } from '@tiptap/extension-table-header'
import { TableCell } from '@tiptap/extension-table-cell'
import { RichAudio, RichVideo } from './RichMedia'
import { uploadFile } from '../../api/upload'

const props = withDefaults(defineProps<{
  modelValue: string
  placeholder?: string
}>(), {
  placeholder: '写点什么，支持标题、图片、视频、表格和代码块',
})

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
}>()

type DialogType = 'link' | 'image' | 'video' | 'audio'

const dialog = reactive({
  open: false,
  type: 'link' as DialogType,
  url: '',
  label: '',
})

const mediaInput = ref<HTMLInputElement | null>(null)
const mediaUploading = ref(false)
const mediaProgress = ref(0)

const dialogTitle = {
  link: '插入链接',
  image: '插入图片',
  video: '插入视频',
  audio: '插入音频',
}

const editor = useEditor({
  content: props.modelValue || '<p></p>',
  extensions: [
    StarterKit.configure({
      heading: { levels: [1, 2, 3] },
      link: {
        openOnClick: false,
        autolink: true,
        linkOnPaste: true,
        HTMLAttributes: { target: '_blank', rel: 'noopener noreferrer' },
      },
    }),
    Image.configure({ allowBase64: false, inline: false }),
    Placeholder.configure({ placeholder: props.placeholder }),
    Table.configure({ resizable: true }),
    TableRow,
    TableHeader,
    TableCell,
    RichVideo,
    RichAudio,
  ],
  editorProps: {
    attributes: { class: 'nx-rich-content nx-rich-editor-content' },
  },
  onUpdate: ({ editor: current }) => {
    emit('update:modelValue', current.getHTML())
  },
})

watch(
  () => props.modelValue,
  (value) => {
    if (!editor.value) return
    const next = value || '<p></p>'
    if (next !== editor.value.getHTML()) {
      editor.value.commands.setContent(next, { emitUpdate: false })
    }
  },
)

function openDialog(type: DialogType) {
  if (!editor.value) return
  dialog.type = type
  dialog.url = type === 'link' ? String(editor.value.getAttributes('link').href ?? '') : ''
  dialog.label = ''
  dialog.open = true
}

function escapeHtml(value: string) {
  return value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

function isSafeLink(value: string) {
  return /^(https?:\/\/|mailto:)/i.test(value)
}

function isSafeMedia(value: string) {
  return /^https?:\/\//i.test(value)
}

function applyDialog() {
  if (!editor.value) return
  const url = dialog.url.trim()
  if (!url) {
    message.warning('请输入地址')
    return
  }
  if (dialog.type === 'link') {
    if (!isSafeLink(url)) {
      message.warning('链接只支持 http、https 或 mailto')
      return
    }
    if (editor.value.state.selection.empty) {
      const label = escapeHtml(dialog.label.trim() || url)
      editor.value.chain().focus()
        .insertContent(`<a href="${escapeHtml(url)}" target="_blank" rel="noopener noreferrer">${label}</a>`)
        .run()
    } else {
      editor.value.chain().focus().extendMarkRange('link')
        .setLink({ href: url }).run()
    }
  } else if (dialog.type === 'image') {
    if (!isSafeMedia(url)) {
      message.warning('图片地址必须以 http 或 https 开头')
      return
    }
    editor.value.chain().focus().setImage({
      src: url,
      alt: dialog.label.trim(),
    }).run()
  } else if (dialog.type === 'video') {
    if (!isSafeMedia(url)) {
      message.warning('视频地址必须以 http 或 https 开头')
      return
    }
    editor.value.chain().focus().insertContent({
      type: 'richVideo',
      attrs: { src: url },
    }).run()
  } else {
    if (!isSafeMedia(url)) {
      message.warning('音频地址必须以 http 或 https 开头')
      return
    }
    editor.value.chain().focus().insertContent({
      type: 'richAudio',
      attrs: { src: url },
    }).run()
  }
  dialog.open = false
}

function removeLink() {
  editor.value?.chain().focus().unsetLink().run()
  dialog.open = false
}

function chooseMedia() {
  mediaInput.value?.click()
}

async function onMediaFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || !editor.value) return
  const isImage = file.type.startsWith('image/')
  const isVideo = file.type.startsWith('video/')
  const isAudio = file.type.startsWith('audio/')
  if (!isImage && !isVideo && !isAudio) {
    message.warning('只支持图片、视频和音频文件')
    return
  }
  mediaUploading.value = true
  mediaProgress.value = 0
  try {
    const src = await uploadFile(file, {
      chunkSize: 5 * 1024 * 1024,
      onProgress: (percent) => {
        mediaProgress.value = percent
      },
    })
    if (isImage) {
      editor.value.chain().focus().setImage({ src, alt: file.name }).run()
    } else if (isVideo) {
      editor.value.chain().focus().insertContent({ type: 'richVideo', attrs: { src } }).run()
    } else {
      editor.value.chain().focus().insertContent({ type: 'richAudio', attrs: { src } }).run()
    }
    message.success('媒体上传完成')
  } catch {
    message.error('媒体上传失败，请重试')
  } finally {
    mediaUploading.value = false
  }
}

function insertTable() {
  editor.value?.chain().focus()
    .insertTable({ rows: 3, cols: 3, withHeaderRow: true }).run()
}

function clearFormat() {
  editor.value?.chain().focus().unsetAllMarks().clearNodes().run()
}
</script>

<template>
  <div class="nx-rich-editor">
    <div v-if="editor" class="nx-rich-toolbar">
      <button type="button" title="撤销" @click="editor.chain().focus().undo().run()">撤销</button>
      <button type="button" title="重做" @click="editor.chain().focus().redo().run()">重做</button>
      <span class="nx-toolbar-sep" />

      <button
        type="button"
        :class="{ active: editor.isActive('heading', { level: 1 }) }"
        @click="editor.chain().focus().toggleHeading({ level: 1 }).run()"
      >H1</button>
      <button
        type="button"
        :class="{ active: editor.isActive('heading', { level: 2 }) }"
        @click="editor.chain().focus().toggleHeading({ level: 2 }).run()"
      >H2</button>
      <button
        type="button"
        :class="{ active: editor.isActive('heading', { level: 3 }) }"
        @click="editor.chain().focus().toggleHeading({ level: 3 }).run()"
      >H3</button>
      <span class="nx-toolbar-sep" />

      <button
        type="button"
        class="nx-toolbar-strong"
        :class="{ active: editor.isActive('bold') }"
        @click="editor.chain().focus().toggleBold().run()"
      >B</button>
      <button
        type="button"
        class="nx-toolbar-em"
        :class="{ active: editor.isActive('italic') }"
        @click="editor.chain().focus().toggleItalic().run()"
      >I</button>
      <button
        type="button"
        class="nx-toolbar-underline"
        :class="{ active: editor.isActive('underline') }"
        @click="editor.chain().focus().toggleUnderline().run()"
      >U</button>
      <button
        type="button"
        :class="{ active: editor.isActive('strike') }"
        @click="editor.chain().focus().toggleStrike().run()"
      >删除线</button>
      <button
        type="button"
        :class="{ active: editor.isActive('code') }"
        @click="editor.chain().focus().toggleCode().run()"
      >行内代码</button>
      <span class="nx-toolbar-sep" />

      <button
        type="button"
        :class="{ active: editor.isActive('bulletList') }"
        @click="editor.chain().focus().toggleBulletList().run()"
      >无序列表</button>
      <button
        type="button"
        :class="{ active: editor.isActive('orderedList') }"
        @click="editor.chain().focus().toggleOrderedList().run()"
      >有序列表</button>
      <button
        type="button"
        :class="{ active: editor.isActive('blockquote') }"
        @click="editor.chain().focus().toggleBlockquote().run()"
      >引用</button>
      <button
        type="button"
        :class="{ active: editor.isActive('codeBlock') }"
        @click="editor.chain().focus().toggleCodeBlock().run()"
      >代码块</button>
      <button type="button" @click="editor.chain().focus().setHorizontalRule().run()">分割线</button>
      <span class="nx-toolbar-sep" />

      <button type="button" @click="openDialog('link')">链接</button>
      <button type="button" @click="openDialog('image')">图片</button>
      <button type="button" @click="openDialog('video')">视频</button>
      <button type="button" @click="openDialog('audio')">音频</button>
      <input
        ref="mediaInput"
        type="file"
        accept="image/*,video/*,audio/*"
        hidden
        @change="onMediaFile"
      >
      <button type="button" :disabled="mediaUploading" @click="chooseMedia">
        {{ mediaUploading ? `上传中 ${mediaProgress}%` : '上传媒体' }}
      </button>
      <button type="button" @click="insertTable">表格</button>
      <button type="button" @click="clearFormat">清除格式</button>
    </div>

    <EditorContent :editor="editor" />
    <div v-if="editor" class="nx-table-tools">
      <span>表格：</span>
      <button type="button" @click="editor.chain().focus().addRowAfter().run()">加行</button>
      <button type="button" @click="editor.chain().focus().addColumnAfter().run()">加列</button>
      <button type="button" @click="editor.chain().focus().deleteRow().run()">删行</button>
      <button type="button" @click="editor.chain().focus().deleteColumn().run()">删列</button>
      <button type="button" @click="editor.chain().focus().deleteTable().run()">删表</button>
    </div>

    <a-modal
      v-model:open="dialog.open"
      :title="dialogTitle[dialog.type]"
      ok-text="插入"
      cancel-text="取消"
      @ok="applyDialog"
    >
      <a-form layout="vertical">
        <a-form-item label="地址">
          <a-input
            v-model:value="dialog.url"
            placeholder="https://"
            @press-enter="applyDialog"
          />
        </a-form-item>
        <a-form-item v-if="dialog.type === 'link' || dialog.type === 'image'" label="显示文字 / 图片说明">
          <a-input v-model:value="dialog.label" placeholder="可选" @press-enter="applyDialog" />
        </a-form-item>
      </a-form>
      <template v-if="dialog.type === 'link'" #footer>
        <a-button @click="removeLink">移除链接</a-button>
        <a-button @click="dialog.open = false">取消</a-button>
        <a-button type="primary" @click="applyDialog">插入</a-button>
      </template>
    </a-modal>
  </div>
</template>

<style scoped>
.nx-rich-editor {
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  background: var(--nx-surface);
  overflow: hidden;
}
.nx-rich-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  padding: 8px 10px;
  border-bottom: 1px solid var(--nx-rule);
  background: color-mix(in srgb, var(--nx-surface) 80%, var(--nx-paper));
}
.nx-rich-toolbar button,
.nx-table-tools button {
  border: 1px solid transparent;
  border-radius: 4px;
  background: transparent;
  color: var(--nx-ink-2);
  cursor: pointer;
  font-size: 12px;
  line-height: 24px;
  padding: 0 8px;
}
.nx-rich-toolbar button:hover,
.nx-table-tools button:hover {
  background: var(--nx-surface-hover);
  border-color: var(--nx-rule);
}
.nx-rich-toolbar button.active {
  color: var(--nx-seal);
  border-color: var(--nx-seal);
}
.nx-toolbar-strong { font-weight: 700; }
.nx-toolbar-em { font-style: italic; }
.nx-toolbar-underline { text-decoration: underline; }
.nx-toolbar-sep {
  width: 1px;
  height: 18px;
  margin: 0 4px;
  background: var(--nx-rule);
}
.nx-table-tools {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 6px 10px;
  border-top: 1px solid var(--nx-rule);
  color: var(--nx-ink-3);
  font-size: 12px;
}
</style>
