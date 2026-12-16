package com.Resume.Ai.parser;

import com.Resume.Ai.config.ResumeValidationProperties;
import com.Resume.Ai.exception.ResumeParsingException;
import com.Resume.Ai.validation.ResumeFileValidator;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.tika.detect.DefaultDetector;
import org.apache.tika.mime.MediaType;
import org.apache.tika.parser.AutoDetectParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResumeParserTest {

    private ResumeParser parser;

    @BeforeEach
    void setUp() {
        parser = new ResumeParser();
    }

    @Test
    @DisplayName("Identifies canonical sections")
    void parse_sampleResume_extractsCanonicalSections() {
        String resumeContent = """
                Rahul Kata
                Email: rahul@example.com | Phone: 123-456-7890

                CAREER OBJECTIVE
                Motivated Java Backend Developer.

                EDUCATIONAL QUALIFICATIONS
                B.Tech in CSE, CGPA 8.5

                VIRTUAL EXPERIENCE
                Backend Intern at ACME Corp
                Worked on Spring Boot APIs.

                PERSONAL PROJECTS
                TalentPrep Authentication System
                • Built authentication microservice using Spring Boot.
                • Implemented JWT authentication and refresh tokens.
                Technologies: Java, Spring Boot, Redis, JWT

                TECHNICAL SKILLS & TOOLS
                Languages: Java, SQL, HTML, CSS

                COURSES & CERTIFICATIONS
                AWS Certified Cloud Practitioner

                AWARDS & ACHIEVEMENTS
                1st Place Hackathon Winner

                LANGUAGE PROFICIENCY
                English, Telugu
                """;

        Resource resource = new ByteArrayResource(resumeContent.getBytes());
        ParsedResumeText parsed = parser.parse(resource, "text/plain");
        Map<String, String> sections = parsed.sections();

        assertThat(sections).containsKeys(
                "CONTACT", "SUMMARY", "EDUCATION", "EXPERIENCE", "PROJECTS",
                "SKILLS", "CERTIFICATIONS", "ACHIEVEMENTS", "LANGUAGES");
        assertThat(sections.get("CONTACT")).contains("Rahul Kata").contains("123-456-7890");
        assertThat(sections.get("PROJECTS")).contains("TalentPrep Authentication System");
    }

    @Test
    @DisplayName("Removes duplicated multi-line PDF extraction blocks")
    void parse_duplicateBlocks_areCollapsed() {
        String resumeContent = """
                Rahul Kata
                EDUCATION
                B.Tech | Vignana Bharathi Institute of Technology | CGPA 7.88
                XII | Sri Chaitanya Junior College | 83%
                SSC | Balaji High School | GPA 9.5
                B.Tech | Vignana Bharathi Institute of Technology | CGPA 7.88
                XII | Sri Chaitanya Junior College | 83%
                SSC | Balaji High School | GPA 9.5

                EXPERIENCE
                JP Morgan Chase & Co. - Software Engineering Virtual Experience
                • Completed practical software engineering tasks.
                • Applied programming concepts to financial data processing.
                JP Morgan Chase & Co. - Software Engineering Virtual Experience
                • Completed practical software engineering tasks.
                • Applied programming concepts to financial data processing.
                """;

        ParsedResumeText parsed = parser.parse(
                new ByteArrayResource(resumeContent.getBytes()),
                "text/plain");

        assertThat(parsed.normalizedText())
                .contains("B.Tech | Vignana Bharathi Institute of Technology | CGPA 7.88")
                .contains("JP Morgan Chase & Co. - Software Engineering Virtual Experience");

        assertThat(parsed.sections().get("EDUCATION").split("B.Tech", -1)).hasSize(2);
        assertThat(parsed.sections().get("EXPERIENCE")
                .split("JP Morgan Chase & Co.", -1)).hasSize(2);
    }

    @Test
    @DisplayName("Moves contact URLs out of unrelated sections")
    void parse_contactLines_doNotRemainInCertificationSection() {
        String resumeContent = """
                CERTIFICATIONS
                AWS Educate - Foundations of Prompt Engineering
                JPMorgan Chase & Co. - Software Engineering Virtual Experience
                mailto:rahul@example.com
                https://linkedin.com/in/rahul
                https://github.com/rahul
                """;

        ParsedResumeText parsed = parser.parse(
                new ByteArrayResource(resumeContent.getBytes()),
                "text/plain");

        assertThat(parsed.sections().get("CERTIFICATIONS"))
                .contains("AWS Educate")
                .doesNotContain("linkedin.com")
                .doesNotContain("github.com");

        assertThat(parsed.sections().get("CONTACT"))
                .contains("rahul@example.com")
                .contains("linkedin.com")
                .contains("github.com");
    }

    @Test
    @DisplayName("Validates and extracts text from a real PDF document")
    void parse_realPdf_extractsTextAndValidatesMime() throws Exception {
        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(PDType1Font.HELVETICA, 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("SUMMARY");
                cs.newLineAtOffset(0, -20);
                cs.showText("Senior Java Developer with Spring Boot experience.");
                cs.endText();
            }
            doc.save(out);
            pdfBytes = out.toByteArray();
        }

        ResumeValidationProperties props = new ResumeValidationProperties();
        props.setAllowedMimeTypes(List.of("application/pdf"));
        new ResumeFileValidator(props).validate(
                new MockMultipartFile("file", "resume.pdf", "application/pdf", pdfBytes));

        ParsedResumeText parsed = parser.parse(new ByteArrayResource(pdfBytes), "application/pdf");
        assertThat(parsed.normalizedText()).contains("Senior Java Developer with Spring Boot experience.");
        assertThat(parsed.sections().get("SUMMARY")).contains("Senior Java Developer");
    }

    @Test
    @DisplayName("Handles AES-encrypted PDF cleanly via BouncyCastle without missing class errors")
    void parse_encryptedPdf_throwsResumeParsingException() throws Exception {
        byte[] encryptedPdf;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner123", "user123", new AccessPermission());
            policy.setEncryptionKeyLength(256);
            doc.protect(policy);
            doc.save(out);
            encryptedPdf = out.toByteArray();
        }

        assertThatThrownBy(() -> parser.parse(new ByteArrayResource(encryptedPdf), "application/pdf"))
                .isInstanceOf(ResumeParsingException.class);
    }

    @Test
    @DisplayName("Validates and extracts text from a real DOCX document")
    void parse_realDocx_extractsTextAndValidatesMime() throws Exception {
        byte[] docxBytes;
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("SKILLS");
            doc.createParagraph().createRun().setText("Java, PostgreSQL, Redis, Docker");
            doc.write(out);
            docxBytes = out.toByteArray();
        }

        ResumeValidationProperties props = new ResumeValidationProperties();
        props.setAllowedMimeTypes(List.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document"));
        new ResumeFileValidator(props).validate(
                new MockMultipartFile(
                        "file",
                        "resume.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        docxBytes));

        ParsedResumeText parsed = parser.parse(
                new ByteArrayResource(docxBytes),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        assertThat(parsed.normalizedText()).contains("Java, PostgreSQL, Redis, Docker");
        assertThat(parsed.sections().get("SKILLS")).contains("PostgreSQL");
    }

    @Test
    @DisplayName("Registers PDF, DOC, and DOCX parsers and container detectors")
    void tikaModules_includePdfDocAndDocxSupport() {
        AutoDetectParser autoDetectParser = new AutoDetectParser();
        assertThat(autoDetectParser.getParsers())
                .containsKeys(
                        MediaType.application("pdf"),
                        MediaType.application("msword"),
                        MediaType.application("vnd.openxmlformats-officedocument.wordprocessingml.document"));

        DefaultDetector detector = new DefaultDetector();
        assertThat(detector.getDetectors())
                .extracting(d -> d.getClass().getSimpleName())
                .contains("POIFSContainerDetector", "DefaultZipContainerDetector");
    }
}
