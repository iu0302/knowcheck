# KnowCheck · 知识库体检

[在线示例报告](https://iu0302.github.io/knowcheck/) · [下载 JAR](https://github.com/iu0302/knowcheck/releases/latest) · [自动化测试](https://github.com/iu0302/knowcheck/actions/workflows/ci.yml) · [English](README.en.md)

把 PDF、Word、Markdown 和 TXT 文档放进 RAG 知识库前，先检查哪些文件重复、哪些没有提取到有效正文、哪些段落可能被截断。KnowCheck 在本地运行，无需数据库、模型密钥或订阅。

**试一试**　打开[示例报告](https://iu0302.github.io/knowcheck/)，点击「高度相似」。两份虚构的退货政策有 93.1% 的字面相似度，但期限从 7 天改成了 15 天。报告会标亮摘录中的差异，保留哪个版本由你决定。在线示例仅展示内置样本。

![包含重复、相似、读取异常和分块问题的示例报告](docs/example.png)

## 本地运行

安装 Java 21，从 [Releases](https://github.com/iu0302/knowcheck/releases/latest) 下载 JAR，在下载目录执行以下命令。

```bash
java -Xmx512m -jar knowcheck-0.1.0.jar
```

访问 [127.0.0.1:8787](http://127.0.0.1:8787/)，拖入文件，点击「开始体检」。可按问题类型、文件名筛选，展开记录查看位置、原文和建议。导出的单文件 HTML 可断网查看，保留所有检测结果和筛选功能。新建体检或关闭网页前请保存需要的报告。按 Ctrl+C 关闭服务。

## 报告怎么看

| 检查 | 判定规则 | 处理建议 |
|---|---|---|
| 正文重复 | 提取文本经 Unicode NFC 规范化并折叠空白后相同 | 核对来源，保留主版本 |
| 高度相似 | 正文至少 30 个字符，用连续三个字符组成的多重集合计算 Dice 系数，达到 0.75 时提示 | 核对版本和数字差异 |
| 读取异常 | 空白、解析失败、替换符、部分控制字符、未映射字形或编码回退 | 重新导出，扫描件可先做 OCR |
| 文本块长度 | 少于 30 或超过 800 个 Unicode 码点，短的 # 标题除外 | 核对上下文后合并或拆分 |
| 疑似截断 | 段尾逗号、顿号等，或中文括号、引号、书名号计数不匹配 | 对照原件与相邻段落 |

重复文档只和首份代表文档关联。相似比较仅在不同正文的代表文档间进行。界面按文档对或单份文档上的规则计数，同一规则对一份文档最多列出 4 处文本块摘录。「涉及文档」按上传编号去重，包括参与对比的两份文档。未命中规则不代表内容正确。

TXT、Markdown 以空行分段，支持 UTF-8、带 BOM 的 UTF-16 和 GB18030 回退。DOC 读取段落，DOCX 读取正文段落及表格，PDF 按页提取文字层。文本块只用于预检，实际检索系统可能采用不同分块策略。此版本不包含 OCR、语义冲突判断或答案评测。

## 数据与限制

- 默认仅监听本机回环地址，无登录和多租户隔离。请在可信环境中处理可信文件，不要直接暴露给公网。
- 每批 1–24 份，单份 ≤ 8 MB，整个请求 ≤ 32 MB，一次运行一个上传任务。单份提取正文最多 250,000 个 UTF-16 单元、5,000 个非空块，PDF 最多 150 页，DOCX 展开后最多 32 MB、1,000 个条目。解析失败单独列出。
- 上传由本机 Spring Boot 服务处理，框架可能使用临时文件。应用不建文档库，不改写源文件，不向外部 AI 服务发送正文。导出报告包含文件名和原文摘录，分享前请审阅。
- 小批量比较采用排序后的字符三元组和双指针交集。每份正文生成一次特征，先按长度排除不可能达到阈值的文档对。最坏情况下仍需两两比较。

## 开发与接口

使用 JDK 21、Maven 3.9+ 构建。前端采用原生 HTML、CSS 和 JavaScript，随 Spring Boot 打包。PDF 与 Word 分别由 Apache PDFBox 和 Apache POI 解析。

```bash
mvn clean verify
java -jar target/knowcheck-0.1.0.jar
```

在另一终端请求接口，批量上传时重复使用 `files` 字段。

```bash
curl http://127.0.0.1:8787/api/example
curl -H "X-KnowCheck: 1" -F "files=@a.md" -F "files=@b.txt" http://127.0.0.1:8787/api/check
```

响应中的 `files` 列出编号、文件名、字符数和块数，`issues` 提供分类、优先级、关联文件编号、说明、建议与证据。建议用合成文档复现问题，避免在公开 Issue 中上传内部资料。

[CI](.github/workflows/ci.yml) 构建 JAR 并通过浏览器实测上传、筛选、离线导出和手机布局。主分支通过后只发布内置样本生成的报告。可在启动本地服务并安装 Chrome 后运行 `npm install --no-save --ignore-scripts playwright-core@1.66.0` 和 `node scripts/smoke.cjs` 复现浏览器测试。

[MIT License](LICENSE)
