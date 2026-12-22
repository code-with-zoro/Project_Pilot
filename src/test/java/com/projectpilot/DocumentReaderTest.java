package com.projectpilot;

import com.projectpilot.integration.documentation.*;
import com.projectpilot.exceptions.custom.ApiException;
import java.io.ByteArrayOutputStream;
import java.util.zip.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DocumentReaderTest {
    final DocumentReader reader=new DocumentReader();

    @Test void pdfPageMetadata() throws Exception {
        var buffer=new ByteArrayOutputStream();
        try(var pdf=new PDDocument()) {
            var page=new PDPage();
            pdf.addPage(page);
            try(var content=new PDPageContentStream(pdf,page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                content.newLineAtOffset(20,500);
                content.showText("Pilot PDF");
                content.endText();
            }
            pdf.save(buffer);
        }
        assertEquals(new DocumentReader.Section("Page 1","Pilot PDF"),
            reader.read("guide.pdf",buffer.toByteArray()).getFirst());
    }

    @Test void wordAndHtml() throws Exception {
        var buffer=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(buffer)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write("<document><p><t>Example text</t></p></document>".getBytes());
        }
        assertEquals("Example text",reader.read("file.docx",buffer.toByteArray()).getFirst().body());
        assertEquals("Example",reader.read("file.html","<p>Example</p><script>ignored</script>".getBytes())
            .getFirst().body());
        assertEquals(2,reader.read("doc.txt","a".repeat(2000).getBytes()).size());
    }

    @Test void restrictedUrls() {
        var http=new DocumentationHttp("docs.example.org");
        assertEquals("docs.example.org",http.check("https://docs.example.org/guide").getHost());
        for(String url:java.util.List.of("http://docs.example.org","https://other.example.org/",
            "https://docs.example.org:8080/","https://127.0.0.1/","https://user@docs.example.org/"))
            assertThrows(ApiException.class,()->http.check(url));
    }
}
