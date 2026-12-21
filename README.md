# KnowCheck · 本地 AI 知识库与文档体检

[在线示例报告](https://iu0302.github.io/knowcheck/) · [下载 JAR](https://github.com/iu0302/knowcheck/releases/latest) · [自动化测试](https://github.com/iu0302/knowcheck/actions/workflows/ci.yml) · [English](README.en.md)

先检查 PDF、Word、Markdown 和 TXT 的文档质量，再选择要入库的文件。用自然语言搜索本机文档，查看 AI 回答、来源文件和原文位置。文档体检可以独立运行，知识库使用 Spring AI、Ollama 和 Apache Lucene，无需外部数据库。

![本地模型对示例退货政策的实际回答及引用片段](docs/knowledge.png)

**试一试**　打开[示例报告](https://iu0302.github.io/knowcheck/)，点击「高度相似」。两份虚构的退货政策有 93.1% 的字面相似度，但期限从 7 天改成了 15 天。报告会标亮摘录中的差异，保留哪个版本由你决定。在线示例仅展示内置样本。

![包含重复、相似、读取异常和分块问题的示例报告](docs/example.png)

## 本地运行

安装 Java 21，从 [Releases](https://github.com/iu0302/knowcheck/releases/latest) 下载 JAR，在下载目录执行以下命令。

```bash
java -Xmx512m -jar knowcheck-0.3.0.jar
```

访问 [127.0.0.1:8787](http://127.0.0.1:8787/)，拖入文件，点击「开始体检」。可按问题类型、文件名筛选，展开记录查看位置、原文和建议。导出的单文件 HTML 可断网查看，保留所有检测结果和筛选功能。新建体检或关闭网页前请保存需要的报告。按 Ctrl+C 关闭服务。

### 使用 AI 知识库

在同一台电脑启动 [Ollama](https://ollama.com/download)，准备[向量模型](https://ollama.com/library/qwen3-embedding:0.6b)和[问答模型](https://ollama.com/library/qwen2.5:1.5b)。首次拉取需要联网。模型单独下载，请遵守各自许可。

```bash
ollama pull qwen3-embedding:0.6b
ollama pull qwen2.5:1.5b
```

1. 打开 [AI 知识库](http://127.0.0.1:8787/knowledge.html)，点击「刷新状态」。
2. 点击「加入示例文档」体验三份虚构的售后说明，或点击「添加文档」选择自己的资料。文件会逐份提交，单份失败时该文件不会部分入库。
3. 提问「签收后最晚几天能申请退货？」。对照引用的文件名、行号和原文核实回答。取消「生成 AI 回答」可单独测试向量检索，仅需向量模型。
4. 点击「移除」将对应文档从检索中移除。原始文件保留。重启后仍可检索未移除的文档。

**数据边界**　体检不会自动入库。选择添加的文档会在本机保存文件名、正文片段、向量和内容摘要，默认目录为 `~/.knowcheck/library`。索引未加密。移除是逻辑删除，旧索引段可能暂时保留。应用默认仅连接 `127.0.0.1:11434`，请使用本机可信的 Ollama 服务及本地模型。配置云模型或转发代理可能把内容发到外部。在线示例仅展示体检功能。

**检索与问答**　以页或段落为边界，长块按句末优先切分，每个片段最多 420 个 Unicode 码点，重叠 60 个。Spring AI 调用 Ollama 生成向量，每批最多 8 条。Lucene 使用归一化向量做近邻检索，最多返回 5 个片段。余弦相似度默认门槛为 0.48，未达到时跳过生成。达标的前 3 条以内交给问答模型。答案只接受有效的引用编号，缺少模型或引用时仍可核对检索结果。引用编号有效无法保证内容正确，模型也可能遗漏条件，请以原文为准。

**运行限制**　单用户本地库最多 200 份文档、每份最多 256 个片段，单次处理一个请求。显式入库每个请求上传一份不超过 8 MB 的文档。仅支持 1–1024 维向量。模型摘要变化会阻止混用新旧向量，请恢复原模型或指定新目录重建。可通过以下启动参数覆盖默认值。

| 参数 | 默认值 |
|---|---|
| `--knowcheck.directory` | 用户主目录下的 `.knowcheck/library` |
| `--knowcheck.ollama-port` | `11434` |
| `--knowcheck.embedding` | `qwen3-embedding:0.6b` |
| `--knowcheck.chat` | `qwen2.5:1.5b` |
| `--knowcheck.minimum-similarity` | `0.48`，按自己的标注集调整 |

### 跨文档内容对照

例如，售后规定和帮助中心都写着普通会员可以退货，但一个写 **7 天**，另一个写 **15 天**。两段语义非常接近，简单去重可能丢掉最需要核对的信息。

1. 打开[内容对照](http://127.0.0.1:8787/knowledge.html#review)。空库可点「加入对照示例」，把四份虚构的退货说明存入本地库。它们也会参与问答，体验后可逐份移除。
2. 选「对照示例 · 售后规定.txt」并点击「开始对照」。对照帮助中心时，注意两个期限。对照会员权益时，先看两份规定面向的人群是否相同。
3. 在客服手册的候选卡片上点击「AI 复核」，查看本地模型给出的判断、理由和编辑建议。确认是否适合合并前请核对上下文。此操作不修改文件和索引。
4. 点击「导出 JSON」保存本次显示的片段对和已完成的复核。文件包含文档名、原文与模型输出，请勿直接公开。刷新页面后复核结果不保留。

![四份示例文档的真实对照结果](docs/review.png)

**如何选出候选**　复用已提交的 Lucene 向量，无需再次生成向量。对选中文档的每个片段，从其他文档中查找最多 4 个近邻，保留余弦相似度至少 0.70 的片段对，按相似度展示最多 12 组。0.88 及以上且没有其他差异提示时标为疑似重复。相似度不是正确率，未展示的片段仍可能存在问题。

**如何复核**　合并空白后相同的正文、部分中文适用人群差异及相同表述中的阿拉伯数值变化直接使用规则提示。其余候选可单独调用本地问答模型。数字、单位或否定表达不一致时，不采纳自动合并建议。模型和规则都可能漏检或误报，无法判断哪份文件有效。不要仅凭提示删除内容。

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
- 体检上传由本机 Spring Boot 服务处理，框架可能使用临时文件。体检不写入知识库，不改写源文件，不调用模型。导出报告包含文件名和原文摘录，分享前请审阅。
- 小批量比较采用排序后的字符三元组和双指针交集。每份正文生成一次特征，先按长度排除不可能达到阈值的文档对。最坏情况下仍需两两比较。

## 开发与接口

使用 JDK 21、Maven 3.9+ 构建。前端采用原生 HTML、CSS 和 JavaScript，随 Spring Boot 打包。PDF 与 Word 分别由 Apache PDFBox 和 Apache POI 解析。

```bash
mvn clean verify
java -jar target/knowcheck-0.3.0.jar
```

在另一终端请求接口，批量上传时重复使用 `files` 字段。

```bash
curl http://127.0.0.1:8787/api/example
curl -H "X-KnowCheck: 1" -F "files=@a.md" -F "files=@b.txt" http://127.0.0.1:8787/api/check
```

响应中的 `files` 列出编号、文件名、字符数和块数，`issues` 提供分类、优先级、关联文件编号、说明、建议与证据。建议用合成文档复现问题，避免在公开 Issue 中上传内部资料。

[CI](.github/workflows/ci.yml) 构建 JAR 并通过浏览器实测上传、筛选、离线导出和手机布局。主分支通过后只发布内置样本生成的报告。可在启动本地服务并安装 Chrome 后运行 `npm install --no-save --ignore-scripts playwright-core@1.66.0` 和 `node scripts/smoke.cjs` 复现浏览器测试。

### 知识库接口与实测

以下命令使用本地知识库。查询时 `generate` 默认为 false，设为 true 启用问答。删除时将 `DOCUMENT_ID` 替换为实际文档编号。

```bash
curl -H "X-KnowCheck: 1" http://127.0.0.1:8787/api/library
curl -H "X-KnowCheck: 1" -F "file=@a.md" http://127.0.0.1:8787/api/library/documents
curl -H "X-KnowCheck: 1" -H "Content-Type: application/json" -d '{"question":"多久可以退货？","generate":true}' http://127.0.0.1:8787/api/library/query
curl -X DELETE -H "X-KnowCheck: 1" http://127.0.0.1:8787/api/library/documents/DOCUMENT_ID
```

CI 使用测试向量检查索引、撤销、引用和错误处理。另有[真实模型浏览器测试](scripts/live-knowledge.cjs)，需要两个默认模型和 Chrome。用独立空目录启动测试服务，再在另一终端运行脚本。脚本添加并移除三份测试文档，检查实际生成、仅检索、无关问题和手机布局。不要连接日常使用的库。

```bash
java -jar target/knowcheck-0.3.0.jar --server.port=8789 --knowcheck.directory=target/live-test-library
node scripts/live-knowledge.cjs
```

对照接口同样要求 `X-KnowCheck: 1`。用 `GET /api/library/documents/{id}/review` 取候选，`scanned` 是已检查的源片段数，`found` 是筛选后截断前的候选数。将某组 `left`、`right` 的文件编号和位置作为 JSON 字段 `leftId`、`leftLocation`、`rightId`、`rightLocation` 提交至 `POST /api/library/assess`。服务从当前索引重新读取原文，失效引用返回 409。

在同一套独立测试环境中，执行 `node scripts/live-review.cjs` 验证示例入库、对照、AI 复核、导出和移除。脚本需要空测试库，两项真实模型测试应依次运行。

[MIT License](LICENSE)
