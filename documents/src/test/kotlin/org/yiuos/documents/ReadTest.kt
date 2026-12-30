package org.yiuos.documents

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

fun zip(name: String, vararg parts: Pair<String, String>): File = File.createTempFile("doc", name).also { file -> ZipOutputStream(file.outputStream()).use { out -> for ((part, text) in parts) { out.putNextEntry(ZipEntry(part)); out.write(text.toByteArray()); out.closeEntry() } } }
fun file(name: String, text: String, set: java.nio.charset.Charset = Charsets.UTF_8): File = File.createTempFile("doc", name).also { it.writeBytes(text.toByteArray(set)) }

/** What is on the sheet of a Word or book file. */
class ReadTest {
    private fun words(doc: Doc) = doc.pieces.filterIsInstance<Words>()

    @Test fun readsWord() {
        val doc = Read.word(zip(".docx",
            "word/styles.xml" to """<w:styles><w:style w:type="paragraph" w:styleId="Kop1"><w:name w:val="heading 1"/></w:style></w:styles>""",
            "word/numbering.xml" to """<w:numbering><w:abstractNum w:abstractNumId="3"><w:lvl w:ilvl="0"><w:numFmt w:val="decimal"/></w:lvl></w:abstractNum><w:abstractNum w:abstractNumId="4"><w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/></w:lvl></w:abstractNum><w:num w:numId="1"><w:abstractNumId w:val="3"/></w:num><w:num w:numId="2"><w:abstractNumId w:val="4"/></w:num></w:numbering>""",
            "word/_rels/document.xml.rels" to """<Relationships><Relationship Id="rId7" Target="media/image1.png"/></Relationships>""", "word/media/image1.png" to "PNG",
            "word/document.xml" to """<?xml version="1.0"?><w:document><w:body>
<w:p><w:pPr><w:pStyle w:val="Kop1"/></w:pPr><w:r><w:t>Letter &amp; more</w:t></w:r></w:p>
<w:p><w:r><w:t xml:space="preserve">About the </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>deposit</w:t></w:r><w:r><w:rPr><w:b w:val="0"/><w:i/></w:rPr><w:t xml:space="preserve"> of 420</w:t><w:br/><w:t>euros</w:t></w:r><w:del><w:r><w:delText>gone</w:delText></w:r></w:del></w:p>
<w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr><w:r><w:t>First</w:t></w:r></w:p><w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr><w:r><w:t>Second</w:t></w:r></w:p>
<w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="2"/></w:numPr></w:pPr><w:r><w:t>Dot</w:t></w:r></w:p>
<w:tbl><w:tr><w:tc><w:p><w:r><w:t>Rent</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>420</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
<w:p><w:r><w:drawing><a:blip r:embed="rId7"/></w:drawing></w:r></w:p></w:body></w:document>"""))
        val all = words(doc); assertEquals(Words("Letter & more", 1), all[0])
        assertEquals("About the deposit of 420\neuros", all[1].text); assertEquals(listOf(Look(10, 17, bold = true), Look(17, 24, slant = true), Look(25, 30, slant = true)), all[1].looks)
        assertEquals(listOf("1.", "2.", "•"), all.drop(2).map { it.bullet }); assertEquals(listOf(listOf("Rent", "420")), doc.pieces.filterIsInstance<Table>().single().rows)
        assertEquals("PNG", doc.picture(doc.pieces.filterIsInstance<Shown>().single().name)!!.decodeToString())
    }

    @Test fun readsOpenDocument() {
        val doc = Read.word(zip(".odt", "content.xml" to """<office:document-content><office:automatic-styles><style:style style:name="T1" style:family="text"><style:text-properties fo:font-weight="bold"/></style:style></office:automatic-styles><office:body><office:text><text:tracked-changes><text:p>old</text:p></text:tracked-changes><text:h text:outline-level="2">Plan</text:h><text:p>One<text:s text:c="2"/><text:span text:style-name="T1">two</text:span><text:tab/>three</text:p><text:list><text:list-item><text:p>Milk</text:p></text:list-item></text:list><table:table><table:table-row><table:table-cell><text:p>a</text:p></table:table-cell><table:table-cell><text:p>b</text:p></table:table-cell></table:table-row></table:table></office:text></office:body></office:document-content>"""))
        assertEquals(listOf(Words("Plan", 2), Words("One  two\tthree", looks = listOf(Look(5, 8, bold = true))), Words("Milk", bullet = "•"), Table(listOf(listOf("a", "b")))), doc.pieces)
    }

    private fun book(vararg more: Pair<String, String>) = zip(".epub", "mimetype" to "application/epub+zip", "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""",
        "OEBPS/content.opf" to """<package><metadata><dc:title>The lighthouse keeper</dc:title><dc:creator>M. K.</dc:creator><meta name="cover" content="c"/></metadata><manifest><item id="c" href="pic/cover.jpg" media-type="image/jpeg"/><item id="a" href="one%20a.xhtml" media-type="application/xhtml+xml"/><item id="b" href="two.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="a"/><itemref idref="b"/></spine></package>""",
        "OEBPS/pic/cover.jpg" to "JPG", "OEBPS/one a.xhtml" to "<html><head><title>x</title><style>p{}</style></head><body><h1>Chapter 1</h1><p>The boat came\n on <i>Thursdays</i>,&nbsp;if the sea&#8217;s calm.</p><p><img src=\"pic/cover.jpg\" alt=\"Sea\"/></p></body></html>",
        "OEBPS/two.xhtml" to "<html><body><h1>Chapter 2</h1><div>He counted<br/>the potatoes.</div><ul><li>One</li></ul></body></html>", *more)

    @Test fun readsBooks() {
        val doc = Read.book(book()); assertEquals("The lighthouse keeper", doc.title); assertEquals("M. K.", doc.by); assertEquals("JPG", doc.picture(doc.cover!!)!!.decodeToString())
        assertEquals(listOf("Chapter 1", "The boat came on Thursdays, if the sea’s calm.", "Chapter 2", "He counted\nthe potatoes.", "One"), words(doc).map { it.text }); assertEquals("Sea", doc.pieces.filterIsInstance<Shown>().single().about)
        assertEquals(listOf(Chapter("Chapter 1", 0), Chapter("Chapter 2", 3)), doc.chapters)
    }
    @Test fun saysWhenAShopLockedABook() { val e = assertThrows(IOException::class.java) { Read.book(book("META-INF/encryption.xml" to """<encryption><EncryptedData><EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/><CipherData><CipherReference URI="OEBPS/two.xhtml"/></CipherData></EncryptedData></encryption>""")) }; assertTrue(e.message!!.contains("shop")) }
    /** Some books hide only their letters, which are not needed. */
    @Test fun lockedLettersDoNotMatter() { assertEquals(6, Read.book(book("META-INF/encryption.xml" to """<encryption><EncryptedData><CipherReference URI="OEBPS/f.otf"/></EncryptedData></encryption>""")).pieces.size) }

    @Test fun readsTexts() {
        assertEquals(listOf(Words("Recipe", 1), Words("Two eggs and flour.", looks = listOf(Look(4, 8, bold = true))), Words("Milk", bullet = "•"), Words("Stir", bullet = "2.")), Read.text(file(".md", "# Recipe\n\nTwo **eggs** and\nflour.\n\n- Milk\n2. Stir")).pieces)
        assertEquals(listOf("One", "Two"), words(Read.text(file(".txt", "One\r\n\r\nTwo\n"))).map { it.text }); assertEquals("Καλημέρα", words(Read.text(file(".txt", "Καλημέρα", charset("windows-1253")))).single().text)
        assertEquals(listOf("Γεια you", "Next"), words(Read.text(file(".rtf", """{\rtf1\ansi\ansicpg1253{\fonttbl{\f0 Arial;}}{\*\generator x}\f0 \'c3\'e5\'e9\'e1 \b you\b0\par Ne\u120?t\par}"""))).map { it.text })
        assertEquals(listOf(Words("Hi", 2), Words("a < b")), Read.text(file(".html", "<script>x()</script><h2>Hi</h2><p>a &lt; b")).pieces)
    }

    private val strings = "xl/sharedStrings.xml" to "<sst><si><t>Month</t></si><si><r><t>Fo</t></r><r><t>od</t></r></si><si><t>December</t></si></sst>"
    @Test fun readsExcel() {
        val sheets = Read.sheets(zip(".xlsx", "xl/workbook.xml" to """<workbook><sheets><sheet name="Months" sheetId="1" r:id="rId1"/><sheet name="Hidden" sheetId="3" state="hidden" r:id="rId1"/><sheet name="Savings" sheetId="2" r:id="rId2"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Target="/xl/worksheets/sheet2.xml"/></Relationships>""", strings,
            "xl/styles.xml" to """<styleSheet><numFmts><numFmt numFmtId="170" formatCode="dd/mm/yyyy"/></numFmts><cellXfs><xf numFmtId="0"/><xf numFmtId="170"/><xf numFmtId="9"/><xf numFmtId="4"/></cellXfs></styleSheet>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row><row r="3"><c r="A3" t="s"><v>2</v></c><c r="B3" s="1"><v>46022</v></c><c r="C3"><f>SUM(C1:C2)</f><v>356.10000000000002</v></c><c r="D3" s="2"><v>0.25</v></c><c r="E3" s="3"><v>1234.5</v></c><c r="F3" t="b"><v>1</v></c></row></sheetData></worksheet>""",
            "xl/worksheets/sheet2.xml" to """<worksheet><sheetData><row><c t="inlineStr"><is><t>Deposit</t></is></c><c><v>420</v></c></row></sheetData></worksheet>"""))
        assertEquals(listOf("Months", "Savings"), sheets.map { it.name }); val first = sheets[0].rows; assertEquals(listOf("Month", "", "Food"), first[0].map { it.text }); assertTrue(first[1].isEmpty())
        assertEquals(listOf("December", "31.12.2025", "356.1", "25%", "1,234.50", "Yes"), first[2].map { it.text }); assertEquals("SUM(C1:C2)", first[2][2].formula); assertEquals(listOf("Deposit", "420"), sheets[1].rows[0].map { it.text })
    }
    @Test fun readsOtherSheets() {
        val ods = Read.sheets(zip(".ods", "content.xml" to """<office:spreadsheet><table:table table:name="A"><table:table-row><table:table-cell office:value-type="string"><text:p>Rent</text:p></table:table-cell><table:table-cell table:number-columns-repeated="2" office:value-type="float" office:value="420" table:formula="of:=SUM([.B2:.B4])"><text:p>420,00</text:p></table:table-cell><table:table-cell table:number-columns-repeated="16000"/></table:table-row><table:table-row table:number-rows-repeated="1048000"><table:table-cell/></table:table-row></table:table></office:spreadsheet>""")).single()
        assertEquals(1, ods.rows.size); assertEquals(listOf("Rent", "420,00", "420,00"), ods.rows[0].map { it.text }); assertEquals(Cell("420,00", 420.0, "SUM(B2:B4)"), ods.rows[0][1])
        assertEquals(listOf(listOf("a", "b;c", "say \"hi\""), listOf("1,5", "x\ny", "")), Read.sheets(file(".csv", "a;\"b;c\";\"say \"\"hi\"\"\"\r\n1,5;\"x\ny\";\r\n")).single().rows.map { row -> row.map { it.text } }); assertEquals(1.5, Read.sheets(file(".csv", "1,5;2")).single().rows[0][0].number)
    }
    @Test fun saysWhatItCannotRead() {
        assertTrue(assertThrows(IOException::class.java) { Read.word(File.createTempFile("old", ".doc").apply { writeBytes(byteArrayOf(-48, -49, 17, -32, 0, 0)) }) }.message!!.contains("old"))
        assertThrows(IOException::class.java) { Read.word(file(".docx", "nothing")) }; assertThrows(IOException::class.java) { Read.book(zip(".epub", "a" to "b")) }
    }
    @Test fun aPageIsAboutAsLongAsInABook() { val doc = Doc(List(30) { Words("x".repeat(500)) }); assertEquals(11, doc.pages); assertEquals(1, doc.pageOf(0)); assertEquals(4, doc.pageOf(10)); assertEquals(9, doc.pieceOf(4)); assertEquals(1, Doc(emptyList()).pages) }

    // Sheets

    private val home = Sheet("Months", listOf("Month Rent Food", "September 420 288", "October 420 301", "December 420 356", "Together 1260 945").mapIndexed { r, row -> row.split(' ').mapIndexed { c, it -> Cell(it, it.toDoubleOrNull(), if (r == 4 && c > 0) "SUM(${"ABC"[c]}2:${"ABC"[c]}4)" else "") } })
    @Test fun sortsAColumn() {
        assertEquals(listOf(0, 3, 2, 1, 4), home.order(2, true)); assertEquals(listOf(0, 1, 2, 3, 4), home.order(2, false)); assertEquals(listOf(0, 3, 2, 1, 4), home.order(0, false))
        assertEquals(1, home.heads); assertEquals(setOf(0), Sheet("x", listOf(listOf(Cell("1", 1.0)), listOf(Cell("2", 2.0)))).let { setOf(it.heads) })
    }
    @Test fun explainsACell() {
        assertEquals("December, Food" to "356, the most in this column", home.explain(3, 2)); assertEquals("September, Food" to "288, the least in this column", home.explain(1, 2)); assertEquals("October, Rent" to "420", home.explain(2, 1))
        assertEquals("Together, Food" to "945, the sum of C2 to C4", home.explain(4, 2)); assertEquals("A2" to "September", home.explain(1, 0).let { "A2" to it.second }); val odd = Sheet("x", listOf(listOf(Cell("7", 7.0, "IF(A2>3,B2*2,0)")))); assertEquals("A1" to "7, counted with IF(A2>3,B2*2,0)", odd.explain(0, 0))
    }
}
