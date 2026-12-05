package com.privateview.ui;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/** Native "open file" dialog (Windows + macOS) via the TinyFileDialogs that ships with Minecraft's LWJGL. */
final class FilePicker {
    static String pickVideo() {
        try (MemoryStack st = MemoryStack.stackPush()) {
            String[] pats = {"*.mp4", "*.m4v", "*.mov", "*.webm", "*.mkv", "*.avi"};
            PointerBuffer filters = st.mallocPointer(pats.length);
            for (String p : pats) filters.put(st.UTF8(p));
            filters.flip();
            return TinyFileDialogs.tinyfd_openFileDialog("Choose a video", "", filters, "Video files", false);
        } catch (Throwable t) {
            return null;
        }
    }
}
