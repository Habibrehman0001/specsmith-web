import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class SpecSmith {

    // =========================================================================
    // 1. DOMAIN MODELS & ENUMS
    // =========================================================================

    enum Severity { HIGH, MEDIUM, LOW }

    enum TestType { POSITIVE, NEGATIVE, BOUNDARY }

    record SampleReq(String id, String text) {}

    record AmbiguityFlag(String ruleName, Severity severity, String matchedText, String reason, String clarificationQuestion) {}

    record TestScenario(String testId, String reqId, TestType type, String title, String expectedOutcome) {}

    record RequirementAnalysis(
            String reqId,
            String rawText,
            int clarityScore,
            List<AmbiguityFlag> flags,
            List<TestScenario> testScenarios,
            String aiEnhancedNotes
    ) {}

    // =========================================================================
    // 2. STRATEGY PATTERN: AMBIGUITY DETECTION RULES
    // =========================================================================

    interface AmbiguityRule {
        String getRuleName();
        Optional<AmbiguityFlag> evaluate(String requirement);
    }

    static class VagueAdverbRule implements AmbiguityRule {
        private static final Pattern PATTERN = Pattern.compile(
                "\\b(quickly|fast|seamlessly|efficiently|user-friendly|intuitive|robust|scalable|etc\\.?|and so on|appropriate|timely)\\b",
                Pattern.CASE_INSENSITIVE
        );

        @Override
        public String getRuleName() { return "Vague Qualifier / Subjective Term"; }

        @Override
        public Optional<AmbiguityFlag> evaluate(String req) {
            Matcher matcher = PATTERN.matcher(req);
            List<String> matches = new ArrayList<>();
            while (matcher.find()) {
                matches.add(matcher.group());
            }
            if (matches.isEmpty()) return Optional.empty();

            String joined = String.join(", ", new LinkedHashSet<>(matches));
            return Optional.of(new AmbiguityFlag(
                    getRuleName(),
                    Severity.HIGH,
                    joined,
                    "Subjective terms ('" + joined + "') cannot be objectively tested or verified.",
                    "What are the exact measurable SLAs, response time thresholds, or complete enumerated list replacing '" + joined + "'?"
            ));
        }
    }

    static class MissingActorRule implements AmbiguityRule {
        private static final Pattern ACTOR_PATTERN = Pattern.compile(
                "\\b(user|admin|administrator|customer|client|manager|analyst|system|service|api|applicant|employee)\\b",
                Pattern.CASE_INSENSITIVE
        );

        @Override
        public String getRuleName() { return "Missing Persona / Actor"; }

        @Override
        public Optional<AmbiguityFlag> evaluate(String req) {
            if (!ACTOR_PATTERN.matcher(req).find()) {
                return Optional.of(new AmbiguityFlag(
                        getRuleName(),
                        Severity.HIGH,
                        "No explicit actor found",
                        "Requirement uses passive voice or omits who initiates/receives the action.",
                        "Which specific user role(s) or system service is authorized to trigger and view this action?"
                ));
            }
            return Optional.empty();
        }
    }

    static class MissingQuantifierRule implements AmbiguityRule {
        private static final Pattern ACTION_WITH_LIMITS = Pattern.compile(
                "\\b(upload|file|password|limit|maximum|minimum|retry|attempt|timeout|session|batch|records|size|length)\\b",
                Pattern.CASE_INSENSITIVE
        );
        private static final Pattern NUMBER_PATTERN = Pattern.compile("\\b\\d+\\b");

        @Override
        public String getRuleName() { return "Unquantified Constraint / Boundary"; }

        @Override
        public Optional<AmbiguityFlag> evaluate(String req) {
            if (ACTION_WITH_LIMITS.matcher(req).find() && !NUMBER_PATTERN.matcher(req).find()) {
                return Optional.of(new AmbiguityFlag(
                        getRuleName(),
                        Severity.MEDIUM,
                        "Constraint keyword without numeric value",
                        "Mentions limits/files/retries/sessions without explicit numeric bounds.",
                        "What are the exact minimum, maximum, and default numeric limits (e.g., max MB, char length, retry count)?"
                ));
            }
            return Optional.empty();
        }
    }

    static class MissingErrorHandlingRule implements AmbiguityRule {
        private static final Pattern FAILURE_HANDLING = Pattern.compile(
                "\\b(fail|error|invalid|reject|exception|fallback|timeout|unauthorized|denied)\\b",
                Pattern.CASE_INSENSITIVE
        );

        @Override
        public String getRuleName() { return "Missing Exception / Failure Path"; }

        @Override
        public Optional<AmbiguityFlag> evaluate(String req) {
            if (!FAILURE_HANDLING.matcher(req).find()) {
                return Optional.of(new AmbiguityFlag(
                        getRuleName(),
                        Severity.LOW,
                        "Happy-path only",
                        "Describes expected behavior only; failure/exception handling is unspecified.",
                        "What HTTP status, error message, or rollback behavior should occur when validation fails or an external dependency is down?"
                ));
            }
            return Optional.empty();
        }
    }

    // =========================================================================
    // 3. CORE ENGINE: ANALYZER & TEST SCENARIO GENERATOR
    // =========================================================================

    static class SpecEngine {
        private final List<AmbiguityRule> rules;
        private final GenAiClient genAiClient;

        public SpecEngine(GenAiClient genAiClient) {
            this.rules = List.of(
                    new VagueAdverbRule(),
                    new MissingActorRule(),
                    new MissingQuantifierRule(),
                    new MissingErrorHandlingRule()
            );
            this.genAiClient = genAiClient;
        }

        public RequirementAnalysis analyze(String reqId, String rawText) {
            List<AmbiguityFlag> flags = rules.stream()
                    .map(rule -> rule.evaluate(rawText))
                    .flatMap(Optional::stream)
                    .collect(Collectors.toList());

            int penalty = flags.stream().mapToInt(f -> switch (f.severity()) {
                case HIGH -> 25;
                case MEDIUM -> 15;
                case LOW -> 10;
            }).sum();
            int clarityScore = Math.max(10, 100 - penalty);

            List<TestScenario> tests = generateTestScenarios(reqId, rawText);
            String aiNotes = genAiClient.enrichRequirement(rawText);

            return new RequirementAnalysis(reqId, rawText, clarityScore, flags, tests, aiNotes);
        }

        private List<TestScenario> generateTestScenarios(String reqId, String rawText) {
            List<TestScenario> scenarios = new ArrayList<>();
            String lower = rawText.toLowerCase();

            scenarios.add(new TestScenario(
                    reqId + "-TC01",
                    reqId,
                    TestType.POSITIVE,
                    "Verify standard end-to-end execution with valid inputs",
                    "System completes action successfully and persists state as specified in " + reqId + "."
            ));

            String negFocus = lower.contains("upload") ? "unsupported file format or corrupted payload"
                    : lower.contains("login") || lower.contains("auth") ? "unauthorized role or expired credentials"
                    : "missing mandatory fields or malformed input";

            scenarios.add(new TestScenario(
                    reqId + "-TC02",
                    reqId,
                    TestType.NEGATIVE,
                    "Verify system behavior on " + negFocus,
                    "System blocks execution, logs audit event, and returns clear validation error without crashing."
            ));

            Matcher numMatcher = Pattern.compile("\\b(\\d+)\\b").matcher(rawText);
            String boundaryDetail = numMatcher.find()
                    ? "exact threshold N=" + numMatcher.group(1) + " and N+1 overflow"
                    : "empty/zero input and maximum payload threshold (pending clarification)";

            scenarios.add(new TestScenario(
                    reqId + "-TC03",
                    reqId,
                    TestType.BOUNDARY,
                    "Verify boundary condition at " + boundaryDetail,
                    "System accepts exact upper/lower valid bound and gracefully rejects out-of-bound input."
            ));

            return scenarios;
        }
    }

    // =========================================================================
    // 4. OPTIONAL GEN AI INTEGRATION (JAVA HTTPCLIENT + OFFLINE FALLBACK)
    // =========================================================================

    static class GenAiClient {
        private final String apiKey;
        private final HttpClient httpClient;

        public GenAiClient() {
            this.apiKey = System.getenv("GEMINI_API_KEY");
            this.httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(8))
                    .build();
        }

        public boolean isLiveEnabled() {
            return apiKey != null && !apiKey.isBlank();
        }

        public String enrichRequirement(String requirement) {
            if (!isLiveEnabled()) {
                return "[Offline Rule-Based Mode] Set GEMINI_API_KEY env var to enable live LLM acceptance-criteria rewrite. "
                        + "Suggested Gherkin template: GIVEN an authorized actor, WHEN the action is triggered with valid parameters, "
                        + "THEN the system confirms completion within agreed SLA.";
            }

            try {
                String prompt = "You are a Senior Programmer Analyst. Rewrite this requirement into 3 concise Gherkin (Given/When/Then) acceptance criteria: "
                        + requirement.replace("\"", "'");

                String jsonBody = """
                        {
                          "contents": [{"parts": [{"text": "%s"}]}]
                        }
                        """.formatted(prompt);

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey))
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(15))
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    return extractTextFromGeminiJson(response.body());
                } else {
                    return "[GenAI Fallback - HTTP " + response.statusCode() + "] Using offline deterministic rules.";
                }
            } catch (Exception e) {
                return "[GenAI Offline Fallback] Network/API unavailable (" + e.getMessage() + ").";
            }
        }

        private String extractTextFromGeminiJson(String json) {
            int idx = json.indexOf("\"text\":");
            if (idx == -1) return "AI response received (see raw output).";
            int start = json.indexOf("\"", idx + 7) + 1;
            int end = json.indexOf("\"", start);
            while (end > 0 && json.charAt(end - 1) == '\\') {
                end = json.indexOf("\"", end + 1);
            }
            if (start > 0 && end > start) {
                return json.substring(start, end)
                        .replace("\\n", "\n")
                        .replace("\\\"", "\"");
            }
            return "AI acceptance criteria generated.";
        }
    }

    // =========================================================================
    // 5. TRACEABILITY MATRIX & SQL SCHEMA EXPORTER
    // =========================================================================

    static class ArtifactExporter {

        public static void exportAll(List<RequirementAnalysis> analyses, String uncoveredReqId, String uncoveredReqText) throws IOException {
            exportMarkdownReport(analyses, Path.of("SpecSmith_Traceability_Report.md"));
            exportSqlScript(analyses, uncoveredReqId, uncoveredReqText, Path.of("specsmith_traceability.sql"));
        }

        private static void exportMarkdownReport(List<RequirementAnalysis> analyses, Path path) throws IOException {
            StringBuilder md = new StringBuilder();
            md.append("# SpecSmith Requirement Clarity & Traceability Matrix\n");
            md.append("Generated on: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append("\n\n");

            md.append("## 1. Executive Traceability Matrix\n");
            md.append("| Req ID | Clarity Score | Ambiguities Flagged | Linked Test Cases | Status |\n");
            md.append("| :--- | :---: | :---: | :--- | :--- |\n");

            for (RequirementAnalysis a : analyses) {
                String tcIds = a.testScenarios().stream().map(TestScenario::testId).collect(Collectors.joining(", "));
                String status = a.clarityScore() >= 80 ? "Ready for Dev" : "Needs Client Clarification";
                md.append(String.format("| %s | %d/100 | %d | %s | %s |\n",
                        a.reqId(), a.clarityScore(), a.flags().size(), tcIds, status));
            }

            md.append("\n## 2. Detailed Requirement Breakdown\n");
            for (RequirementAnalysis a : analyses) {
                md.append("### ").append(a.reqId()).append(": \"").append(a.rawText()).append("\"\n");
                md.append("- **Clarity Score:** ").append(a.clarityScore()).append("/100\n");
                md.append("- **Client Clarification Questions:**\n");
                if (a.flags().isEmpty()) {
                    md.append("  - None. Requirement is clear.\n");
                } else {
                    for (AmbiguityFlag f : a.flags()) {
                        md.append("  - **[").append(f.severity()).append(" - ").append(f.ruleName()).append("]** ")
                          .append(f.clarificationQuestion()).append("\n");
                    }
                }
                md.append("- **Generated Test Scenarios:**\n");
                for (TestScenario tc : a.testScenarios()) {
                    md.append("  - `").append(tc.testId()).append("` (**").append(tc.type()).append("**): ")
                      .append(tc.title()).append(" -> *Expected:* ").append(tc.expectedOutcome()).append("\n");
                }
                md.append("- **Acceptance Criteria Assistant:** ").append(a.aiEnhancedNotes()).append("\n\n");
            }

            Files.writeString(path, md.toString());
        }

        private static void exportSqlScript(List<RequirementAnalysis> analyses, String uncoveredId, String uncoveredText, Path path) throws IOException {
            StringBuilder sql = new StringBuilder();
            sql.append("-- ============================================================================\n");
            sql.append("-- SpecSmith Relational Traceability Schema & Coverage Gap View\n");
            sql.append("-- Compatible with MySQL 8+, PostgreSQL, and SQLite\n");
            sql.append("-- ============================================================================\n\n");

            sql.append("DROP VIEW IF EXISTS vw_uncovered_requirements;\n");
            sql.append("DROP TABLE IF EXISTS test_cases;\n");
            sql.append("DROP TABLE IF EXISTS clarifications;\n");
            sql.append("DROP TABLE IF EXISTS requirements;\n\n");

            sql.append("""
                    CREATE TABLE requirements (
                        req_id VARCHAR(20) PRIMARY KEY,
                        raw_description TEXT NOT NULL,
                        clarity_score INT NOT NULL CHECK (clarity_score BETWEEN 0 AND 100),
                        status VARCHAR(30) NOT NULL
                    );

                    CREATE TABLE clarifications (
                        clarification_id INT PRIMARY KEY AUTO_INCREMENT,
                        req_id VARCHAR(20) NOT NULL,
                        severity VARCHAR(10) NOT NULL,
                        rule_triggered VARCHAR(100) NOT NULL,
                        question_text TEXT NOT NULL,
                        is_resolved BOOLEAN DEFAULT FALSE,
                        FOREIGN KEY (req_id) REFERENCES requirements(req_id) ON DELETE CASCADE
                    );

                    CREATE TABLE test_cases (
                        test_id VARCHAR(30) PRIMARY KEY,
                        req_id VARCHAR(20) NOT NULL,
                        test_type VARCHAR(20) NOT NULL,
                        scenario_title TEXT NOT NULL,
                        expected_outcome TEXT NOT NULL,
                        FOREIGN KEY (req_id) REFERENCES requirements(req_id) ON DELETE CASCADE
                    );

                    -- View to immediately flag requirements that have ZERO linked test cases
                    CREATE VIEW vw_uncovered_requirements AS
                    SELECT r.req_id, r.raw_description, r.clarity_score, r.status
                    FROM requirements r
                    LEFT JOIN test_cases t ON r.req_id = t.req_id
                    WHERE t.test_id IS NULL;

                    -- Seed Data Generated by SpecSmith Engine
                    """);

            for (RequirementAnalysis a : analyses) {
                String status = a.clarityScore() >= 80 ? "READY" : "NEEDS_CLARIFICATION";
                sql.append(String.format("INSERT INTO requirements (req_id, raw_description, clarity_score, status) VALUES ('%s', '%s', %d, '%s');\n",
                        a.reqId(), escapeSql(a.rawText()), a.clarityScore(), status));

                for (AmbiguityFlag f : a.flags()) {
                    sql.append(String.format("INSERT INTO clarifications (req_id, severity, rule_triggered, question_text) VALUES ('%s', '%s', '%s', '%s');\n",
                            a.reqId(), f.severity(), escapeSql(f.ruleName()), escapeSql(f.clarificationQuestion())));
                }

                for (TestScenario tc : a.testScenarios()) {
                    sql.append(String.format("INSERT INTO test_cases (test_id, req_id, test_type, scenario_title, expected_outcome) VALUES ('%s', '%s', '%s', '%s', '%s');\n",
                            tc.testId(), tc.reqId(), tc.type(), escapeSql(tc.title()), escapeSql(tc.expectedOutcome())));
                }
            }

            sql.append(String.format("\n-- Sample Uncovered Requirement for Gap Analysis Demo\nINSERT INTO requirements (req_id, raw_description, clarity_score, status) VALUES ('%s', '%s', 40, 'DRAFT');\n",
                    uncoveredId, escapeSql(uncoveredText)));

            sql.append("\n-- Query to verify traceability gaps:\n-- SELECT * FROM vw_uncovered_requirements;\n");

            Files.writeString(path, sql.toString());
        }

        private static String escapeSql(String input) {
            return input.replace("'", "''");
        }
    }

    // =========================================================================
    // 6. INTERACTIVE CLI ENTRY POINT
    // =========================================================================

    public static void main(String[] args) {
        GenAiClient genAi = new GenAiClient();
        SpecEngine engine = new SpecEngine(genAi);
        Scanner scanner = new Scanner(System.in);
        List<RequirementAnalysis> sessionAnalyses = new ArrayList<>();

        System.out.println("=================================================================");
        System.out.println("  SPECSMITH - Requirement Clarity & Test Scenario Generator");
        System.out.println("  Engine Mode: " + (genAi.isLiveEnabled() ? "LIVE GEN-AI + RULE ENGINE" : "OFFLINE RULE ENGINE (Deterministic)"));
        System.out.println("=================================================================");

        List<SampleReq> defaultBatch = List.of(
                new SampleReq("REQ-101", "The portal should allow document upload quickly with appropriate size limits, etc."),
                new SampleReq("REQ-102", "Admin must be able to lock a customer account after 3 failed login attempts and display an error message.")
        );

        System.out.println("\nChoose an option:");
        System.out.println("  [1] Run Demo Batch (2 realistic enterprise requirements) + Export Files");
        System.out.println("  [2] Enter your own custom requirement(s) interactively");
        System.out.print("Enter choice (1 or 2): ");

        String choice = scanner.nextLine().trim();

        if ("2".equals(choice)) {
            int counter = 101;
            while (true) {
                System.out.print("\nPaste requirement text (or type 'DONE' to finish & export): ");
                String input = scanner.nextLine().trim();
                if (input.equalsIgnoreCase("DONE")) break;
                if (input.isBlank()) continue;

                String reqId = "REQ-" + counter++;
                RequirementAnalysis result = engine.analyze(reqId, input);
                sessionAnalyses.add(result);
                printAnalysisToConsole(result);
            }
        } else {
            for (SampleReq item : defaultBatch) {
                RequirementAnalysis result = engine.analyze(item.id(), item.text());
                sessionAnalyses.add(result);
                printAnalysisToConsole(result);
            }
        }

        if (!sessionAnalyses.isEmpty()) {
            try {
                ArtifactExporter.exportAll(
                        sessionAnalyses,
                        "REQ-999",
                        "System shall archive legacy audit logs seamlessly."
                );
                System.out.println("\n=================================================================");
                System.out.println("EXPORT COMPLETE! Check your VS Code workspace folder for:");
                System.out.println("  1. SpecSmith_Traceability_Report.md  (Full Traceability Matrix)");
                System.out.println("  2. specsmith_traceability.sql        (SQL Schema + Coverage View)");
                System.out.println("=================================================================");
            } catch (IOException e) {
                System.err.println("Error exporting files: " + e.getMessage());
            }
        }
        scanner.close();
    }

    private static void printAnalysisToConsole(RequirementAnalysis a) {
        System.out.println("\n-----------------------------------------------------------------");
        System.out.printf("[%s] Clarity Score: %d/100%n", a.reqId(), a.clarityScore());
        System.out.println("Requirement : \"" + a.rawText() + "\"");

        System.out.println("\n  >> Ambiguities & Client Clarifications (" + a.flags().size() + "):");
        if (a.flags().isEmpty()) {
            System.out.println("     [OK] No major ambiguities detected.");
        } else {
            for (AmbiguityFlag f : a.flags()) {
                System.out.printf("     - [%s] %s -> Trigger: '%s'%n", f.severity(), f.ruleName(), f.matchedText());
                System.out.printf("       Ask Client: \"%s\"%n", f.clarificationQuestion());
            }
        }

        System.out.println("\n  >> Generated Test Scenarios (" + a.testScenarios().size() + "):");
        for (TestScenario tc : a.testScenarios()) {
            System.out.printf("     - %s [%-8s]: %s%n", tc.testId(), tc.type(), tc.title());
        }

        System.out.println("\n  >> Acceptance Criteria Note:");
        System.out.println("     " + a.aiEnhancedNotes());
    }
}