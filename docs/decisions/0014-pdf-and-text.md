# 0014: Choices made while building PDF and text documents

**What goes in and comes out.** PDF, TXT, Markdown, CSV, HTML and every picture the phone can read go in. Pictures and texts become PDF. A PDF becomes JPEG or PNG pictures, text, or another PDF. Several PDFs and pictures can become one PDF.

**One job can have several inputs.** Until now each file had a job of its own. For a merged PDF the copies of all inputs lie in the folder of one job, and the job stores how many there are. The database did not need a new version. If one copy is gone, the job stops and says that the file cannot be read, because a merged file with a part missing would look complete.

**One result can have several files.** Pages as pictures and split PDFs come out as numbered files, with zeros in front so that they sort correctly.

**Who does what**

| Work | Tool | Why |
| --- | --- | --- |
| Merge, split, reorder, turn, extract text | PdfBox, with its buffer on the disk | Pages are copied as they are, and nothing on them is drawn again |
| Draw pages | Android's `PdfRenderer` | Fast, and kept safe by Android's updates |
| TXT, Markdown and CSV to PDF | Android's text layout and `PdfDocument` | It joins Arabic letters and orders mixed lines |
| HTML to PDF | Android's WebView and its print function | It knows CSS |

**Removed pages are really gone.** Pages that are not chosen leave nothing in the new file: no text, no form fields, no bookmarks and no targets of links. PdfBox's own way of splitting keeps some of that.

**Passwords** stay in memory. A job stores a random key for each password, and the key means nothing after the app was closed. Android draws no locked PDF, so a copy without the lock lies in the app's private storage while a job or the page view needs it. New PDFs have no password, and the sheet says so before the work begins.

**What an author forbids is not done.** A PDF can be readable and still forbid changes or copying. Ta7weel asks for the owner's password then. Android 10 to 17 would draw such a file, so this is Ta7weel's own rule.

**PDFs locked with a certificate** are not supported. PdfBox would need Bouncy Castle for them, about 4 MB of code that also replaces a part of Android's own cryptography for the whole app. It is left out, and the message says that the format is not supported.

**Damaged files.** PdfBox repairs a file that was cut off, and returns the pages it finds without a word. That would look like a complete result, so a file without its end is called damaged.

**HTML has two locks.** The WebView has scripts, network, files and content addresses off, and it refuses every address it is asked for. The page also gets a rule in its head that forbids the same. The emulator tests check the first lock alone as well. Pictures that are inside the page as `data:` still work.

**The print function of the WebView** is made for the print screen. Ta7weel creates its two callbacks in a class in the package `android.print`, a known way that Android lists as unsupported. If a version of Android closes it, or the phone has no WebView, the text of the page goes through the text layout instead and loses its looks.

**Text files.** A line of a TXT file is a paragraph, and its first letter decides whether it starts at the right or the left. UTF-8 and UTF-16 are recognised. Everything else is read as Windows-1256, the usual old encoding of Arabic files, or as Windows-1252 when most letters look Latin. Markdown pictures become their description, because loading them needs the internet, and links show their address. CSV finds its own separator, repeats the head of the table on each page, and uses wide pages when there are many columns.

**Fonts.** The PDFs use the letters of the app itself, IBM Plex Sans and its Arabic. Both are free to embed. Letters that they do not have come from the phone.

**Large files.** A long text is written in parts of 100 pages and joined at the end, because Android keeps a new PDF in memory until it is closed. A page becomes at most 32 megapixels.

**The order of extracted text.** A PDF stores where letters are and not what is read first. PdfBox takes the parts of a line in the order in which they were drawn, which mixed up lines with Arabic and English. It also turned around signs that stand for two letters, such as lam-alef. Lines with Arabic are therefore sorted by where the letters stand, and `ReadingOrder` puts them in the order of reading. A number between an Arabic and an English word can belong to either, because both look the same on the page. Signs above Arabic letters can be missing, because some programs, Android among them, do not name them in the PDFs they write.

**A scanned PDF** ends with "no text" instead of an empty file. Reading the letters in a picture is not in the plan.

**Photos to PDF.** Several photos become one PDF, with A4 pages and narrow margins. The chosen quality sets their resolution on the page, 300 dots per inch at most. Every photo is encoded anew, so location, date and camera are never kept.

**Samples.** `testing/samples/make_documents.py` made every document, with reportlab and pikepdf, so that the files come from other programs than PdfBox.

**The approved pages** are in `engine/document/src/test/pages/`. Claude checked their letters and their order. No person has looked at `mixed-text.png` yet.
