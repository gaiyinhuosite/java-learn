package io.github.gaiyinhuosite.dns;

import java.io.PrintStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public final class Main {

    static final String USAGE = """
            Usage: dns-resolver [options] <name> [type]

              --server host     DNS server, default 127.0.0.1
              --port n          server port, default 53
              --timeout ms      socket timeout, default 2000
              --demo            start a local fake server and query it
              --help, -h

            Types: A, AAAA, CNAME, MX, TXT. Default type is A.
            Exit codes: 0 success, 1 NXDOMAIN or empty answer, 2 usage or query error.
            """;

    private Main() {
    }

    public static void main(String[] args) {
        int code = run(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        String server = "127.0.0.1";
        int port = 53;
        int timeoutMs = 2000;
        boolean demo = false;
        List<String> rest = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--help".equals(arg) || "-h".equals(arg)) {
                out.print(USAGE);
                return 0;
            }
            if ("--demo".equals(arg)) {
                demo = true;
                continue;
            }
            if ("--server".equals(arg) || "--port".equals(arg) || "--timeout".equals(arg)) {
                if (i + 1 >= args.length) {
                    err.println("error: missing value for " + arg);
                    err.print(USAGE);
                    return 2;
                }
                String value = args[++i];
                try {
                    if ("--server".equals(arg)) {
                        server = value;
                    } else if ("--port".equals(arg)) {
                        port = Integer.parseInt(value);
                    } else {
                        timeoutMs = Integer.parseInt(value);
                    }
                } catch (NumberFormatException ex) {
                    err.println("error: bad number for " + arg + ": " + value);
                    return 2;
                }
                continue;
            }
            if (arg.startsWith("--")) {
                err.println("error: unknown option: " + arg);
                err.print(USAGE);
                return 2;
            }
            rest.add(arg);
        }
        if (demo) {
            return runDemo(out, err);
        }
        if (rest.isEmpty() || rest.size() > 2) {
            err.println("error: expected a name and an optional type");
            err.print(USAGE);
            return 2;
        }
        String name = rest.get(0);
        RecordType type;
        try {
            type = rest.size() == 2 ? RecordType.parse(rest.get(1)) : RecordType.A;
        } catch (DnsException ex) {
            err.println("error: " + ex.getMessage());
            return 2;
        }
        try {
            Resolver resolver = new Resolver(new DnsClient(server, port, Duration.ofMillis(timeoutMs)));
            return printResult(resolver.resolve(name, type), out);
        } catch (DnsException ex) {
            err.println("error: " + ex.getMessage());
            return 2;
        }
    }

    static int runDemo(PrintStream out, PrintStream err) {
        try (FakeDnsServer fake = demoZone()) {
            Resolver resolver = new Resolver(new DnsClient("127.0.0.1", fake.port(), Duration.ofSeconds(2)));
            out.println("server 127.0.0.1:" + fake.port());
            printResult(resolver.resolve("www.example.test", RecordType.A), out);
            printResult(resolver.resolve("example.test", RecordType.MX), out);
            printResult(resolver.resolve("example.test", RecordType.TXT), out);
            printResult(resolver.resolve("example.test", RecordType.AAAA), out);
            return 0;
        } catch (DnsException ex) {
            err.println("error: " + ex.getMessage());
            return 2;
        }
    }

    static FakeDnsServer demoZone() {
        return new FakeDnsServer()
                .compress(true)
                .add(DnsRecord.a("example.test", 60, "192.0.2.10"))
                .add(DnsRecord.aaaa("example.test", 60, "2001:db8::10"))
                .add(DnsRecord.cname("www.example.test", 60, "example.test"))
                .add(DnsRecord.mx("example.test", 60, 10, "mail.example.test"))
                .add(DnsRecord.a("mail.example.test", 60, "192.0.2.25"))
                .add(DnsRecord.txt("example.test", 60, List.of("v=demo1", "lab")));
    }

    private static int printResult(ResolveResult result, PrintStream out) {
        out.println("query " + result.queryName() + " " + result.queryType());
        for (String hop : result.cnameChain()) {
            out.println("cname " + hop);
        }
        if (result.rcode() == Rcode.NXDOMAIN) {
            out.println("rcode NXDOMAIN");
            return 1;
        }
        if (result.records().isEmpty()) {
            out.println("rcode " + result.rcode() + " answers 0");
            return 1;
        }
        for (DnsRecord record : result.records()) {
            out.println(record.name() + " " + record.ttl() + " " + record.type() + " " + record.display());
        }
        return 0;
    }
}
