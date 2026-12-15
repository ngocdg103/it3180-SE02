package com.bluemoon.services;

import com.bluemoon.models.FeeCatalog.Row;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Stateless wire serializer. All cells quoted; no caller metadata and no mutations to source rows. */
public final class FeeCatalogCsv {
    private FeeCatalogCsv() { }
    public static final String HEADER="maKhoanThu,tenKhoanThu,loai,hinhThuc,trangThaiHienTai,ngayTraCuuGia,donGiaHieuLuc,ngayApDungGia,tinhTrangGia\r\n";
    public static byte[] serialize(List<Row> rows) {
        var out=new StringBuilder(HEADER);
        for(var r:List.copyOf(rows)) {
            String[] cells={r.maKhoanThu(),protect(r.tenKhoanThu()),r.loai().name(),r.hinhThuc().name(),
                r.trangThaiHienTai().name(),r.ngayTraCuuGia().toString(),
                r.donGiaHieuLuc()==null?"":r.donGiaHieuLuc().toPlainString(),
                r.ngayApDungGia()==null?"":r.ngayApDungGia().toString(),r.tinhTrangGia().name()};
            for(int i=0;i<cells.length;i++){if(i>0)out.append(',');out.append('"').append(cells[i].replace("\"","\"\"")).append('"');}
            out.append("\r\n");
        }
        try {
            var encoded=StandardCharsets.UTF_8.newEncoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(out));
            byte[] bytes=new byte[encoded.remaining()];encoded.get(bytes);return bytes;
        }catch(java.nio.charset.CharacterCodingException invalid){throw new IllegalStateException("Invalid Unicode source",invalid);}
    }
    static String protect(String text) {
        int i=0;
        while(i<text.length()) {int cp=text.codePointAt(i);if(!Character.isWhitespace(cp)&&!Character.isSpaceChar(cp)&&!Character.isISOControl(cp)&&cp!=0xFEFF)break;i+=Character.charCount(cp);}
        return i<text.length()&&"=+-@".indexOf(text.charAt(i))>=0?"'"+text:text;
    }
}
