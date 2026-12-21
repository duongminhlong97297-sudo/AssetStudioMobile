package com.offline.mangacolorizer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var status: TextView
    private lateinit var modelText: TextView
    private lateinit var inputText: TextView
    private lateinit var outputText: TextView

    private var modelFile: File? = null
    private var inputUri: Uri? = null
    private var inputIsFolder = false
    private var outputFolderUri: Uri? = null

    private val pickModel = 1001
    private val pickInput = 1002
    private val pickInputFolder = 1003
    private val pickOutputFolder = 1004

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
            setBackgroundColor(0xFFF6F6F6.toInt())
        }

        val title = TextView(this).apply {
            text = "漫画自动上色 · 离线版"
            textSize = 23f
            setTextColor(0xFF202020.toInt())
        }

        modelText = TextView(this).apply {
            text = "模型：尚未导入"
            textSize = 14f
        }
        inputText = TextView(this).apply {
            text = "输入：尚未选择"
            textSize = 14f
        }
        outputText = TextView(this).apply {
            text = "输出文件夹：尚未选择"
            textSize = 14f
        }
        status = TextView(this).apply {
            text = "请导入 ONNX 模型，选择输入内容和输出文件夹。"
            textSize = 14f
            setTextColor(0xFF303030.toInt())
        }

        layout.addView(title)
        layout.addView(modelText)
        layout.addView(button("导入 ONNX 模型") { openModelPicker() })

        layout.addView(inputText)
        layout.addView(button("选择单张图片") { openInput("image/*") })
        layout.addView(button("选择 ZIP / CBZ") { openInput("*/*") })
        layout.addView(button("选择漫画输入文件夹") { openTreePicker(pickInputFolder) })

        layout.addView(outputText)
        layout.addView(button("选择输出文件夹") { openTreePicker(pickOutputFolder) })

        layout.addView(button("检查并开始执行") { checkBeforeRun() })

        layout.addView(status)
        layout.addView(TextView(this).apply {
            text = "说明：本文件已加入独立的输出文件夹选择和执行前检查。当前仓库的上色推理、图片预处理及 PNG 写入流程尚未实现；检查通过后会明确提示，不能将模型加载成功误报为已完成上色。"
            textSize = 12f
            setTextColor(0xFF8A4B00.toInt())
        })

        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun button(label: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
    }

    private fun openModelPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, pickModel)
    }

    private fun openInput(type: String) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            this.type = type
        }
        startActivityForResult(intent, pickInput)
    }

    private fun openTreePicker(requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        startActivityForResult(intent, requestCode)
    }

    @Deprecated("Using activity result API for compatibility with the starter")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return

        when (requestCode) {
            pickModel -> {
                val uri = data.data ?: return
                status.text = "正在复制 ONNX 模型到应用私有目录…"
                scope.launch {
                    try {
                        val copiedFile = withContext(Dispatchers.IO) {
                            val target = File(filesDir, "colorizer.onnx")
                            val input = contentResolver.openInputStream(uri)
                                ?: error("无法打开所选模型文件")
                            input.use { source ->
                                target.outputStream().use { destination ->
                                    source.copyTo(destination)
                                }
                            }
                            target
                        }
                        modelFile = copiedFile
                        modelText.text =
                            "模型：${copiedFile.name}（${copiedFile.length() / 1024 / 1024} MB）"
                        status.text = "模型已导入。"
                    } catch (e: Exception) {
                        status.text = "模型导入失败：${e.javaClass.simpleName}: ${e.message}"
                    }
                }
            }

            pickInput -> {
                val uri = data.data ?: return
                inputUri = uri
                inputIsFolder = false
                persistReadPermission(uri, data.flags)
                inputText.text = "输入文件：$uri"
                status.text = "已选择输入文件。"
            }

            pickInputFolder -> {
                val uri = data.data ?: return
                inputUri = uri
                inputIsFolder = true
                persistReadPermission(uri, data.flags)
                inputText.text = "输入文件夹：$uri"
                status.text = "已选择漫画输入文件夹。"
            }

            pickOutputFolder -> {
                val uri = data.data ?: return
                outputFolderUri = uri
                persistReadWritePermission(uri, data.flags)
                outputText.text = "输出文件夹：$uri"
                status.text = "输出文件夹已选择，目录访问权限已尝试保存。"
            }
        }
    }

    private fun persistReadPermission(uri: Uri, resultFlags: Int) {
        val flags = resultFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (flags == 0) return
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // The selected document provider may grant only temporary access.
        } catch (_: IllegalArgumentException) {
            // Some providers do not support persistable grants.
        }
    }

    private fun persistReadWritePermission(uri: Uri, resultFlags: Int) {
        val requested = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val flags = resultFlags and requested
        