package app.cricket.realtime;

import app.cricket.chat.ChatMessage;
import java.util.concurrent.ArrayBlockingQueue;
import org.springframework.stereotype.Component;

@Component
public class ChatQueue {
    private final ArrayBlockingQueue<ChatMessage> pending = new ArrayBlockingQueue<>(256);

    // Only the chat producer can wait here. No match or socket lock is held.
    public void publish(ChatMessage message) throws InterruptedException {
        pending.put(message);
    }

    ChatMessage take() throws InterruptedException { return pending.take(); }
}
