package com.bluemoon.export;

import com.bluemoon.models.FeeCatalog.Row;
import java.io.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;

/** Two passes over the same bounded immutable source. At most one source cell and 4KiB writer buffer. */
public final class ExportCsv {
    private ExportCsv(){}
    public static final String HEADER="maKhoanThu,tenKhoanThu,loai,hinhThuc,trangThaiHienTai,ngayTraCuuGia,donGiaHieuLuc,ngayApDungGia,tinhTrangGia\r\n";
    public record Count(int bytes,String digest){}
    public static String[] cells(Row r){return new String[]{r.maKhoanThu(),r.tenKhoanThu(),r.loai().name(),r.hinhThuc().name(),r.trangThaiHienTai().name(),r.ngayTraCuuGia().toString(),r.donGiaHieuLuc()==null?"":r.donGiaHieuLuc().toPlainString(),r.ngayApDungGia()==null?"":r.ngayApDungGia().toString(),r.tinhTrangGia().name()};}
    public static String protect(String s){int i=0;while(i<s.length()){int c=s.codePointAt(i);if(!Character.isWhitespace(c)&&!Character.isSpaceChar(c)&&!Character.isISOControl(c)&&c!=0xfeff)break;i+=Character.charCount(c);}return i<s.length()&&"=+-@".indexOf(s.charAt(i))>=0?"'"+s:s;}
    public static Count write(List<Row> rows,OutputStream target)throws IOException {
        if(rows.size()>1000)throw new IOException("Row limit");
        var md=sha();var counter=new FilterOutputStream(new DigestOutputStream(target,md)){
            int size;
            public void write(int b)throws IOException{if(++size>ExportContract.MAX_BYTES)throw new IOException("Byte limit");out.write(b);}
            public void write(byte[] b,int off,int n)throws IOException{if(n>ExportContract.MAX_BYTES-size)throw new IOException("Byte limit");size+=n;out.write(b,off,n);}
        };
        var writer=new BufferedWriter(new OutputStreamWriter(counter,StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)),4096);
        writer.write(HEADER);
        for(var row:rows){var cells=cells(row);cells[1]=protect(cells[1]);for(int i=0;i<cells.length;i++){if(i>0)writer.write(',');writer.write('"');for(int j=0;j<cells[i].length();j++){char c=cells[i].charAt(j);writer.write(c);if(c=='"')writer.write('"');}writer.write('"');}writer.write("\r\n");}
        writer.flush();return new Count(counter.size,HexFormat.of().formatHex(md.digest()));
    }
    public static MessageDigest sha(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    public static String hash(String text){return HexFormat.of().formatHex(sha().digest(text.getBytes(StandardCharsets.UTF_8)));}
    public static String snapshotDigest(List<Row> rows)throws IOException {
        var digest=sha();for(var row:rows)for(String cell:cells(row)){
            var b=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(cell));
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(b.remaining()).array());digest.update(b);
        }return HexFormat.of().formatHex(digest.digest());
    }
}
