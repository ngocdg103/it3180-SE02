package com.bluemoon.export;

import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import java.io.*;
import java.nio.charset.*;
import java.time.*;
import java.math.*;
import java.util.*;

/** Versioned length-delimited UTF-8; never Java object deserialization. Strict bounds before allocation. */
public final class ExportWire {
    private ExportWire(){}
    public static final String MIME="application/vnd.bluemoon.export-v1";
    public static byte[] encode(Map<String,String> map)throws IOException {
        if(map.size()>32)throw new IOException("Invalid envelope");
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        out.writeInt(1);out.writeInt(map.size());
        for(var e:new TreeMap<>(map).entrySet()){text(out,e.getKey());text(out,e.getValue());}
        if(bytes.size()>1048576)throw new IOException("Envelope limit");return bytes.toByteArray();
    }
    public static Map<String,String> decode(InputStream source,int limit)throws IOException {
        // readNBytes upper-bounds HTTP input, including chunked/misreported lengths.
        byte[] bytes=source.readNBytes(limit+1);if(bytes.length>limit)throw new IOException("Envelope limit");
        var in=new DataInputStream(new ByteArrayInputStream(bytes));
        if(in.readInt()!=1)throw new IOException("Version");int count=in.readInt();
        if(count<0||count>32)throw new IOException("Field limit");var result=new HashMap<String,String>();
        for(int i=0;i<count;i++){String key=text(in,80),value=text(in,limit);if(result.put(key,value)!=null)throw new IOException("Duplicate field");}
        if(in.read()!=-1)throw new IOException("Trailing data");return Map.copyOf(result);
    }
    private static void text(DataOutputStream out,String text)throws IOException {
        byte[] b;
        try{var bfr=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(text));b=new byte[bfr.remaining()];bfr.get(b);}
        catch(CharacterCodingException e){throw new IOException("Unicode");}
        out.writeInt(b.length);out.write(b);
    }
    private static String text(DataInputStream in,int max)throws IOException {
        int n=in.readInt();if(n<0||n>max)throw new IOException("Field limit");byte[] b=in.readNBytes(n);if(b.length!=n)throw new EOFException();
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString();
    }
    public static Filter filter(Map<String,String> m){return Filter.parse(LocalDate.parse(m.get("date")),m.get("kind"),m.get("status"));}
    public static Map<String,String> filter(Filter f){return Map.of("date",f.date().toString(),"kind",f.kind()==null?"ALL":f.kind().name(),"status",f.status()==null?"ALL":f.status().name());}
    public static String rows(List<Row> rows)throws IOException {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);out.writeInt(rows.size());
        for(var r:rows)for(var cell:ExportCsv.cells(r))text(out,cell);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
    public static List<Row> rows(String value)throws IOException {
        if(value.length()>900000)throw new IOException("Row limit");var in=new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(value)));
        int count=in.readInt();if(count<0||count>1000)throw new IOException("Row limit");var rows=new ArrayList<Row>();
        for(int i=0;i<count;i++){String[] c=new String[9];for(int j=0;j<9;j++)c[j]=text(in,4096);
            rows.add(new Row(c[0],c[1],FeeKind.valueOf(c[2]),ChargeMethod.valueOf(c[3]),FeeStatus.valueOf(c[4]),LocalDate.parse(c[5]),c[6].isEmpty()?null:new BigDecimal(c[6]),c[7].isEmpty()?null:LocalDate.parse(c[7]),PriceState.valueOf(c[8])));}
        if(in.read()!=-1)throw new IOException("Trailing rows");return List.copyOf(rows);
    }
}
