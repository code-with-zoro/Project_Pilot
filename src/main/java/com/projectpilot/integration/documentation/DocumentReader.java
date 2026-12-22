package com.projectpilot.integration.documentation;

import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.validators.EventValidator;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import javax.xml.stream.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;
import static org.springframework.http.HttpStatus.*;

@Component
public class DocumentReader {
    public record Section(String label,String body) {}
    private static final int MAX=200_000;

    public List<Section> read(String name,byte[] data) throws Exception {
        String type=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        List<Section> pages=new ArrayList<>();
        if(type.equals("pdf")) {
            try(var pdf=Loader.loadPDF(data)) {
                if(pdf.isEncrypted() || pdf.getNumberOfPages()>250 || !pdf.getCurrentAccessPermission().canExtractContent())
                    throw new ApiException(BAD_REQUEST);
                var reader=new PDFTextStripper();
                int total=0;
                for(int i=1;i<=pdf.getNumberOfPages();i++) {
                    reader.setStartPage(i);
                    reader.setEndPage(i);
                    String text=reader.getText(pdf);
                    if((total+=text.length())>MAX) throw new ApiException(PAYLOAD_TOO_LARGE);
                    pages.add(new Section("Page "+i,text));
                }
            }
        } else {
            String text=type.equals("docx") ? word(data) :
                StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
            String label="Document";
            if(type.equals("html") || type.equals("htm")) {
                var html=Jsoup.parse(text);
                html.select("script,style,nav,footer,form,noscript,iframe,template").remove();
                label=html.title().isBlank() ? "HTML" : html.title();
                text=html.body().wholeText();
            }
            if(text.length()>MAX) throw new ApiException(PAYLOAD_TOO_LARGE);
            pages.add(new Section(label.substring(0,Math.min(255,label.length())),text));
        }
        var chunks=new ArrayList<Section>();
        for(var page:pages) {
            String body=page.body().replaceAll("[\\t ]+"," ").replaceAll("\\R{3,}","\n\n").strip();
            EventValidator.safe(body);
            EventValidator.safe(page.label());
            for(int start=0;start<body.length();) {
                int end=Math.min(body.length(),start+1800);
                if(Character.isHighSurrogate(body.charAt(end-1))) end--;
                chunks.add(new Section(page.label(),body.substring(start,end)));
                if(chunks.size()>128) throw new ApiException(PAYLOAD_TOO_LARGE);
                if(end==body.length()) break;
                start=end-180;
                if(Character.isLowSurrogate(body.charAt(start))) start++;
            }
        }
        if(chunks.isEmpty()) throw new ApiException(BAD_REQUEST);
        return chunks;
    }

    private String word(byte[] bytes) throws Exception {
        var factory=XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
            int left=12_000_000;
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;) {
                byte[] xml=zip.readNBytes(left+1);
                if((left-=xml.length)<0) throw new ApiException(PAYLOAD_TOO_LARGE);
                if(!entry.getName().equals("word/document.xml")) continue;
                var parser=factory.createXMLStreamReader(new ByteArrayInputStream(xml));
                var result=new StringBuilder();
                while(parser.hasNext()) {
                    int event=parser.next();
                    if(event==XMLStreamConstants.START_ELEMENT && parser.getLocalName().equals("t"))
                        result.append(parser.getElementText());
                    if(event==XMLStreamConstants.END_ELEMENT && parser.getLocalName().equals("p"))
                        result.append('\n');
                    if(result.length()>MAX) throw new ApiException(PAYLOAD_TOO_LARGE);
                }
                parser.close();
                return result.toString();
            }
        }
        throw new ApiException(BAD_REQUEST);
    }
}
