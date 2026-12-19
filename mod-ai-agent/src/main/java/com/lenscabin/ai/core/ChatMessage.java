package com.lenscabin.ai.core;

import lombok.Data;
import java.util.ArrayList;
import java.util.List;

/**
 * 对话消息
 */
@Data
public class ChatMessage {
    private String role;        // system / user / assistant
    private String content;
    private Long timestamp;

    public ChatMessage() {}

    public ChatMessage(String role, String content) {
        this.role = role;
        this.content = content;
        this.timestamp = System.currentTimeMillis();
    }

    public static ChatMessage system(String content) {
        return new ChatMessage("system", content);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage("user", content);
    }

    public static ChatMessage assistant(String content) {
        return new ChatMessage("assistant", content);
    }
}
