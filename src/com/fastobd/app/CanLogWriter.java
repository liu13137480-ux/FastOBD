package com.fastobd.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * CAN 录制落盘：CSV，存到手机「下载/FastOBD/」下面，按开始时间命名。
 *
 * <p>为什么不用应用私有目录：普通车主拿到文件是要发给修理厂或厂家的，
 * 私有目录里的东西得先导一次，多一道手续就没人愿意做了。</p>
 *
 * <p>Android 10 起走 MediaStore，不申请任何权限；9 及以下直接写公共目录，
 * 需要一次性存储权限（车机大多是 9/10，两条路都得通）。</p>
 */
public final class CanLogWriter {

    public static final String DIR = "FastOBD";
    /** 单个文件上限 200MB：约 4~5 小时，再多手机空间也扛不住。 */
    private static final long MAX_BYTES = 200L * 1024L * 1024L;

    private OutputStream os;
    private BufferedWriter writer;
    private long bytes;
    private boolean maxed;
    private String fileName = "";
    private String shownPath = "";

    public static String suggestedName() {
        return "FastOBD-CAN-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(new Date()) + ".csv";
    }

    /**
     * 建文件并写表头。
     *
     * @param header 表头行（可多行，每行自动加 "# " 前缀）
     * @return 成功与否；失败时 {@link #error()} 有原因
     */
    public boolean open(Context c, String header) {
        close();
        maxed = false;
        bytes = 0;
        fileName = suggestedName();
        String err = null;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver cr = c.getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/" + DIR);
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new Exception("系统没给文件位置");
                os = cr.openOutputStream(uri);
                shownPath = "下载/" + DIR + "/" + fileName;
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), DIR);
                if (!dir.exists() && !dir.mkdirs()) throw new Exception("建不了目录");
                File f = new File(dir, fileName);
                os = new FileOutputStream(f);
                shownPath = f.getAbsolutePath();
            }
            if (os == null) throw new Exception("打不开文件");
            writer = new BufferedWriter(new OutputStreamWriter(os, "UTF-8"), 8192);
            writer.write('\uFEFF');       // BOM：Windows 版 Excel 没这个会把中文认成乱码
            if (header != null && header.length() > 0) {
                for (String line : header.split("\n")) {
                    writer.write("# " + line);
                    writer.write("\r\n");
                }
            }
            writer.write("时间(s),ID,备注,DLC,数据,周期(ms)");
            writer.write("\r\n");
            bytes = 64;
            return true;
        } catch (Exception e) {
            err = e.getMessage();
            closeQuietly();
            return false;
        } finally {
            lastError = err;
        }
    }

    private String lastError;

    public String error() {
        return lastError == null ? "" : lastError;
    }

    /** 写一行。由采集线程调用，不加锁会在关文件时炸；加了也不慢。 */
    public synchronized void line(String s) {
        if (writer == null) return;
        try {
            writer.write(s);
            writer.write("\r\n");
            bytes += s.length() + 2;
            if (bytes >= MAX_BYTES) {
                maxed = true;
                closeQuietly();
            }
        } catch (Exception e) {
            lastError = e.getMessage();
            closeQuietly();
        }
    }

    public synchronized void close() {
        if (writer != null) {
            try {
                writer.flush();
                writer.flush();
            } catch (Exception ignored) {
            }
        }
        closeQuietly();
    }

    private void closeQuietly() {
        try {
            if (writer != null) writer.close();
        } catch (Exception ignored) {
        }
        try {
            if (os != null) os.close();
        } catch (Exception ignored) {
        }
        writer = null;
        os = null;
    }

    public boolean isOpen() {
        return writer != null;
    }

    public boolean maxed() {
        return maxed;
    }

    public String path() {
        return shownPath;
    }

    public long bytes() {
        return bytes;
    }
}
