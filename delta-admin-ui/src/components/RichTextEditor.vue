<template>
  <div class="rich-text-editor">
    <Toolbar
      class="editor-toolbar"
      :editor="editorRef"
      :defaultConfig="toolbarConfig"
      mode="default"
    />
    <Editor
      class="editor-content"
      :modelValue="modelValue"
      :defaultConfig="editorConfig"
      mode="default"
      @onCreated="handleCreated"
      @onChange="handleChange"
    />
  </div>
</template>

<script setup>
import { shallowRef, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import '@wangeditor/editor/dist/css/style.css'
import { Editor, Toolbar } from '@wangeditor/editor-for-vue'
import { uploadFile } from '@/api/business'

const props = defineProps({
  modelValue: {
    type: String,
    default: ''
  },
  placeholder: {
    type: String,
    default: '请输入商品详情内容...'
  }
})

const emit = defineEmits(['update:modelValue'])

// 编辑器实例必须用 shallowRef，避免 Vue 响应式代理破坏内部状态
const editorRef = shallowRef(null)

// 工具栏配置：仅保留图文排版常用项，去掉视频、代码块、表情、全屏
const toolbarConfig = {
  toolbarKeys: [
    'headerSelect',
    'bold',
    'italic',
    'underline',
    'color',
    'bgColor',
    '|',
    'justifyLeft',
    'justifyCenter',
    'justifyRight',
    '|',
    'bulletedList',
    'numberedList',
    'blockquote',
    '|',
    'uploadImage',
    '|',
    'undo',
    'redo'
  ]
}

// 编辑器配置：自定义图片上传，复用 /common/file/upload 接口
const editorConfig = {
  placeholder: props.placeholder,
  MENU_CONF: {
    uploadImage: {
      async customUpload(file, insertFn) {
        const isImage = file.type && file.type.startsWith('image/')
        const isLt5M = file.size / 1024 / 1024 < 5
        if (!isImage) {
          ElMessage.error('只能上传图片文件')
          return
        }
        if (!isLt5M) {
          ElMessage.error('图片大小不能超过 5MB')
          return
        }
        try {
          const res = await uploadFile(file)
          if (res && res.data) {
            insertFn(res.data, '', res.data)
          } else {
            ElMessage.error('图片上传失败')
          }
        } catch (e) {
          ElMessage.error('图片上传失败')
        }
      }
    }
  }
}

function handleCreated(editor) {
  editorRef.value = editor
}

function handleChange(editor) {
  const html = editor.getHtml()
  // 仅在内容变化时向外同步，避免回显时触发多余更新
  if (html !== props.modelValue) {
    emit('update:modelValue', html)
  }
}

// 组件卸载时销毁编辑器实例，释放内存
onBeforeUnmount(() => {
  const editor = editorRef.value
  if (editor) {
    editor.destroy()
    editorRef.value = null
  }
})
</script>

<style scoped>
.rich-text-editor {
  width: 100%;
  border: 1px solid #dcdfe6;
  border-radius: 6px;
  overflow: hidden;
  line-height: normal;
}

.editor-toolbar {
  border-bottom: 1px solid #e4e7ed;
}

.editor-content {
  height: 360px !important;
  overflow-y: auto;
}
</style>
