# 0017: Choices made while building text and tables from Office documents

**What goes in and comes out.** DOCX, PPTX and ODT become TXT or HTML. XLSX and ODS become CSV. The old DOC, XLS and PPT are not read. Files are never changed.

**Own readers instead of Apache POI.** These files are ZIP archives with XML inside. Android can read both, so no dependency is added. POI would add several megabytes and is made for editing, which is not in the plan.

**LibreOffice** (Office to PDF with its looks) was approved by the owner of the project on 2026-12-23, after a trial on a computer: 15 of 20 documents looked right, and 18 with a free Arabic font in place of Traditional Arabic. It follows in a pull request of its own. It stays only if at least 18 of 20 documents look right on the test phone and each takes less than 30 seconds there.

**The rule for what is kept:** the result has what somebody sees who opens the file.

| Kept | Left out |
| --- | --- |
| Suggested insertions, as Word shows them | Deleted and hidden text, comments, the names of authors |
| Lists with their numbers, footnotes at the end as `[1]` | Headers, footers, page numbers |
| Text boxes, the text of diagrams, simple formulas as `(a+b)/2` | Pictures and charts |
| Slides in their order, with a line `— 3 —` before each in TXT | Hidden slides and speaker notes |
| Hidden rows and columns of a table, because a filter hides them too | Hidden sheets |

The convert sheet says "text only" and what is left out, before the user starts. The sheet of a link does the same, because "then convert to" saves only the new file.

**TXT** has a line for each paragraph. Table cells are separated by tabs, and the places that a merged cell covers are empty. **HTML** is one file without scripts or anything loaded from elsewhere. It keeps headings, lists, merged cells and the direction of each paragraph. Links stay only when they lead to a web page or a mail address.

**CSV** is UTF-8 with a mark at the start, because Excel needs it to show Arabic. Each visible sheet with content becomes a file, named after its number and its name.

- Dates are `2026-07-15` and `2026-07-15 14:30:00`, whatever the file shows, so that every program reads them in the same way. Durations are `30:15:00`. Dates shown in the Hijri calendar are stored as Gregorian ones, and come out like that.
- Numbers have their full value and not the rounded one on the screen. Percentages keep their sign, and codes such as `00042` keep their zeros.
- A formula gives its stored result. Where a program stored none, the formula itself is written, because an empty cell would hide that something is missing.
- A text that begins with `=` is written as it is. Some programs would run it as a formula when they open the CSV. Changing it would damage correct data, and the same text is in the original.

**Hostile files.** An archive can hold 20,000 parts at most, a part may grow to 200 times its packed size once it is beyond 5 MB, and there are limits for the size of a part, the depth of the XML and the number of cells. Beyond them the file is "too large". A document type (`<!DOCTYPE>`) that declares anything, which external entities need, does not occur in real Office files. A file with one is refused as damaged, before anything in it is looked up. Old OpenOffice files only name their type, and that is allowed, because nothing is ever loaded. A test changes random bytes in every sample, and no file may crash the reader.

**Locked files** are recognised and get a message of their own. Unlocking them is not in the plan. They lie inside of the container of the old Office format, so the format detector trusts their name there.

**Real files.** Once, outside of this repository, the 747 Office files in the public tests of Apache POI and Apache Tika were converted. None crashed the reader. Of 121,975 texts in 306 Excel files, all came out. The words of 68 Word and OpenDocument files were compared with LibreOffice's own text, and only deleted text was missing, as intended. What did go wrong is repaired and has tests: old OpenOffice formulas, archives with `\` in their names, empty places for texts in tables, and three unusual rules for list numbers.

**Samples.** `testing/samples/make_office.py` made them with python-docx, python-pptx and openpyxl, and OpenDocument by hand. Approved results are in `engine/office/src/test/expected/`. Claude read them, the Arabic too. The same files are compared on the emulators, because each Android version brings its own XML and ZIP code.
