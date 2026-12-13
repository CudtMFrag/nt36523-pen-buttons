package com.penkeys;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;

/** 常驻 root shell，避免每次按键都 fork 一个 su 进程（降低延迟）。 */
public class Shell {

    private Process p;
    private OutputStreamWriter w;
    private Thread drain;

    public Shell() throws Exception {
        p = new ProcessBuilder("su").redirectErrorStream(true).start();
        w = new OutputStreamWriter(p.getOutputStream());
        drain = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    while (r.readLine() != null) {
                        // 丢弃输出，防止管道写满导致 shell 阻塞
                    }
                } catch (Exception ignored) {
                }
            }
        });
        drain.setDaemon(true);
        drain.start();
    }

    public void exec(String cmd) {
        try {
            w.write(cmd);
            w.write("\n");
            w.flush();
        } catch (Exception e) {
            // 写失败时下次按键会重新建立 shell
            close();
        }
    }

    public boolean alive() {
        return p != null && p.isAlive();
    }

    public void close() {
        try {
            w.close();
        } catch (Exception ignored) {
        }
        try {
            p.destroy();
        } catch (Exception ignored) {
        }
        p = null;
        w = null;
    }
}
