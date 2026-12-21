# KnowCheck

[See the sample report](https://iu0302.github.io/knowcheck/) · [Downloads](https://github.com/iu0302/knowcheck/releases/latest) · [中文](README.md)

Check a small batch of documents before indexing them for retrieval. KnowCheck flags duplicate text, lexical overlap, unreadable files and suspicious block boundaries. The UI is in Chinese. The sample contains eight fictional documents. Select 高度相似 to see two refund windows highlighted side by side.

Download the JAR, run `java -Xmx512m -jar knowcheck-0.3.0.jar` with Java 21 and open [localhost](http://127.0.0.1:8787/). Select files and click 开始体检. Export a standalone interactive HTML file with 导出 HTML. Review the filenames and excerpts before sharing.

## Local RAG

Start Ollama on the same computer. Run `ollama pull qwen3-embedding:0.6b` and `ollama pull qwen2.5:1.5b`. Open the [library](http://127.0.0.1:8787/knowledge.html). Click 加入示例文档 to index sample files or 添加文档 to add your own. Clear 生成 AI 回答 to search without generation.

Spring AI sends passages to the local Ollama endpoint. Lucene stores names, plaintext passages and vectors under `~/.knowcheck/library` only when you explicitly add files. Use trusted local models. The index is unencrypted. Removing a document excludes it from search but does not securely erase old segments. Each library supports up to 200 documents, 256 passages per file and 1024 dimensions. A change to the embedding model digest requires a fresh index. Up to three retrieved passages are passed to the chat model. Compare the generated answer with the original excerpt before relying on it.

![Example answer and citation](docs/knowledge.png)

## Compare documents

Open [Content review](http://127.0.0.1:8787/knowledge.html#review). With an empty library, click 加入对照示例 to add four fictional policies. Choose the first document and click 开始对照. Remove the sample policies after testing because they also participate in Q&A.

Each source passage retrieves up to four neighbors from other documents using the stored Lucene vectors. The UI shows up to 12 pairs with cosine similarity of at least 0.70. Rules flag some changes in numbers, audience and negation. Similarity is a screening signal. Review the original passages and conditions before acting. For eligible pairs click AI 复核 for a local model assessment and editing suggestions. JSON exports include raw text. Review never edits the documents.

![Cross-document review](docs/review.png)

Upload 1–24 trusted documents per batch, up to 8 MB per file and 32 MB per request. PDFBox reads PDF text layers by page. Apache POI reads DOC paragraphs and DOCX paragraphs and tables. Markdown and plain text use blank lines as separators. Scanned pages require external OCR. The server binds to loopback and provides no authentication. Keep it local. Multipart processing may use temporary storage.

The scanner normalizes Unicode to NFC and collapses whitespace for exact matches. Distinct documents of at least 30 code points are compared by multiset Dice similarity over character trigrams with a 0.75 threshold. These signals require human review. They cannot establish semantic agreement or policy validity.

Build with JDK 21 and Maven 3.9+ using `mvn clean verify`. The [workflow](.github/workflows/ci.yml) also exercises the packaged app in a browser and publishes only the built-in sample report.

[MIT License](LICENSE)
