package com.ticketflow.ticket.application;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

public final class TicketQr {
    private TicketQr() { }
    public static byte[] png(String credential) {
        if(credential==null || !credential.matches("[A-Za-z0-9_-]{43}")) throw new IllegalArgumentException("Invalid QR credential");
        try {
            var matrix=new QRCodeWriter().encode(credential,BarcodeFormat.QR_CODE,256,256);
            var image=new BufferedImage(256,256,BufferedImage.TYPE_INT_RGB);
            for(int y=0;y<256;y++) for(int x=0;x<256;x++) image.setRGB(x,y,matrix.get(x,y)?0x000000:0xffffff);
            var bytes=new ByteArrayOutputStream(); if(!ImageIO.write(image,"PNG",bytes)) throw new IllegalStateException("PNG encoder unavailable");
            return bytes.toByteArray();
        } catch(com.google.zxing.WriterException | java.io.IOException failure) { throw new IllegalStateException("Ticket QR generation unavailable"); }
    }
}
