package gr.hua.lego;

import gr.hua.lego.client.LegoSyncClient;
import gr.hua.lego.pdf.ManualPreProcessor;
import gr.hua.lego.server.LegoSyncServer;

import java.util.Arrays;

public class Main {
    public static void main(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }

        String mode = args[0].toLowerCase();
        String[] subArgs = Arrays.copyOfRange(args, 1, args.length);

        switch (mode) {
            case "server" -> LegoSyncServer.main(subArgs);
            case "client" -> LegoSyncClient.main(subArgs);
            case "preprocess" -> ManualPreProcessor.main(subArgs);
            case "test" -> TestRunner.main(subArgs);
            default -> {
                System.err.println("Unknown command: " + mode);
                printUsage();
            }
        }
    }

    private static void printUsage() {
        System.out.println("LEGOSYNC - Collaborative Group Lego Building Application");
        System.out.println("Usage:");
        System.out.println("  java -cp ... gr.hua.lego.Main server [tcpPort] [udpPort] [httpPort]");
        System.out.println("  java -cp ... gr.hua.lego.Main client [serverHost] [serverPort]");
        System.out.println("  java -cp ... gr.hua.lego.Main preprocess [dataDir]");
        System.out.println("  java -cp ... gr.hua.lego.Main test");
    }
}
