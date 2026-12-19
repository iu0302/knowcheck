# KnowCheck

[See the sample report](https://iu0302.github.io/knowcheck/) · [Downloads](https://github.com/iu0302/knowcheck/releases/latest) · [中文](README.md)

Check a small batch of documents before indexing them for retrieval. KnowCheck flags duplicate text, lexical overlap, unreadable files and suspicious block boundaries. The UI is in Chinese. The sample contains eight fictional documents. Select 高度相似 to see two refund windows highlighted side by side.

Download the JAR, run `java -Xmx512m -jar knowcheck-0.1.0.jar` with Java 21 and open [localhost](http://127.0.0.1:8787/). Select files and click 开始体检. Export a standalone interactive HTML file with 导出 HTML. Review the filenames and excerpts before sharing.

Upload 1–24 trusted documents per batch, up to 8 MB per file and 32 MB per request. PDFBox reads PDF text layers by page. Apache POI reads DOC paragraphs and DOCX paragraphs and tables. Markdown and plain text use blank lines as separators. Scanned pages require external OCR. The server binds to loopback and provides no authentication. Keep it local. Multipart processing may use temporary storage.

The scanner normalizes Unicode to NFC and collapses whitespace for exact matches. Distinct documents of at least 30 code points are compared by multiset Dice similarity over character trigrams with a 0.75 threshold. These signals require human review. They cannot establish semantic agreement or policy validity.

Build with JDK 21 and Maven 3.9+ using `mvn clean verify`. The [workflow](.github/workflows/ci.yml) also exercises the packaged app in a browser and publishes only the built-in sample report.

[MIT License](LICENSE)
