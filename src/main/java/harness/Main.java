package harness;

import harness.api.ChatClientFactory;
import harness.api.ChatClientProvider;
import harness.application.chat.ChatService;
import harness.application.session.SessionService;
import harness.config.AppConfig;
import harness.console.ConsoleApplication;
import harness.persistence.session.InMemorySessionRepository;

import java.util.Scanner;

/** Application bootstrap. All interactive behavior lives in the Console Frontend. */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        AppConfig appConfig = AppConfig.load();
        SessionService sessionService = new SessionService(new InMemorySessionRepository(), appConfig);
        ChatClientProvider chatClientProvider = new ChatClientFactory();
        ChatService chatService = new ChatService(sessionService, chatClientProvider);

        ConsoleApplication console = new ConsoleApplication(
                new Scanner(System.in),
                System.out,
                sessionService,
                chatService
        );
        console.run();
    }
}
