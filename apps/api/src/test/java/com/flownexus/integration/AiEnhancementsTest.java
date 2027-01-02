package com.flownexus.integration;

import com.flownexus.modules.aiconfigurator.application.AiConversationService;
import com.flownexus.modules.aiconfigurator.domain.AiConversation;
import com.flownexus.modules.aiconfigurator.domain.ProposalStatus;
import com.flownexus.modules.aiconfigurator.infrastructure.RoutingAiProviderClient;
import com.flownexus.modules.documentintelligence.application.DocumentIntelligenceService;
import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class AiEnhancementsTest {

    @Autowired private OrganizationRepository orgRepo;
    @Autowired private TenantUserRepository userRepo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private IdentityUserService identityUserService;
    @Autowired private DocumentIntelligenceService docService;
    @Autowired private AiConversationService conversationService;
    @Autowired private RoutingAiProviderClient routingAiProviderClient;

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void extractsPdfDocxXlsxRunsMultiTurnConversationsAndEnforcesOwnerIsolation() throws Exception {
        Instant now = Instant.now();
        String uniq = UUID.randomUUID().toString().substring(0, 6);

        UUID tenantId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "AI Enhanced " + uniq, OrganizationStatus.ACTIVE, now));

        UUID admin1Id = UUID.randomUUID();
        TenantUser admin1 = new TenantUser(admin1Id, tenantId, orgId, "ai1-" + uniq + "@org.local",
                passwordEncoder.encode("Pass123!"), "AI Admin 1", TenantUserStatus.ACTIVE, now);
        admin1.markEmailVerified(now);
        userRepo.save(admin1);
        identityUserService.assignRole(tenantId, admin1Id, RoleConstants.TENANT_ORG_ADMIN, null, null);

        UUID admin2Id = UUID.randomUUID();
        TenantUser admin2 = new TenantUser(admin2Id, tenantId, orgId, "ai2-" + uniq + "@org.local",
                passwordEncoder.encode("Pass123!"), "AI Admin 2", TenantUserStatus.ACTIVE, now);
        admin2.markEmailVerified(now);
        userRepo.save(admin2);
        identityUserService.assignRole(tenantId, admin2Id, RoleConstants.TENANT_ORG_ADMIN, null, null);

        AuthenticatedPrincipal p1 = new AuthenticatedPrincipal(
                admin1Id, PrincipalScope.TENANT, tenantId, orgId, admin1.getNormalizedEmail(),
                Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti-1");
        AuthenticatedPrincipal p2 = new AuthenticatedPrincipal(
                admin2Id, PrincipalScope.TENANT, tenantId, orgId, admin2.getNormalizedEmail(),
                Set.of(RoleConstants.TENANT_ORG_ADMIN), 1L, "jti-2");

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p1, null, List.of()));

        // 1. Provider status defaults cleanly to DETERMINISTIC_LOCAL when GEMINI_API_KEY is unset
        assertThat(routingAiProviderClient.status().activeProvider()).isEqualTo("DETERMINISTIC_LOCAL");

        // 2. Real PDF text extraction
        byte[] pdfBytes;
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            pdf.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                cs.beginText();
                cs.setFont(PDType1Font.HELVETICA, 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("Department: AssemblyLine");
                cs.endText();
            }
            pdf.save(out);
            pdfBytes = out.toByteArray();
        }
        UploadedDocument pdfDoc = docService.ingestDocument(
                tenantId, orgId, "sop.pdf", "application/pdf", pdfBytes, p1);
        assertThat(pdfDoc.getExtractedText()).contains("Department: AssemblyLine");

        // 3. Real DOCX text extraction
        byte[] docxBytes;
        try (XWPFDocument docx = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            docx.createParagraph().createRun().setText("Department: QualityAssurance");
            docx.write(out);
            docxBytes = out.toByteArray();
        }
        UploadedDocument docxDoc = docService.ingestDocument(
                tenantId, orgId, "org.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docxBytes, p1);
        assertThat(docxDoc.getExtractedText()).contains("Department: QualityAssurance");

        // 4. Real XLSX text extraction
        byte[] xlsxBytes;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("Departments");
            var row = sheet.createRow(0);
            row.createCell(0).setCellValue("Department: Logistics");
            wb.write(out);
            xlsxBytes = out.toByteArray();
        }
        UploadedDocument xlsxDoc = docService.ingestDocument(
                tenantId, orgId, "matrix.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsxBytes, p1);
        assertThat(xlsxDoc.getExtractedText()).contains("Department: Logistics");

        // 5. Persistent multi-turn conversation + immutable proposal generation
        AiConversation conv = conversationService.createConversation(
                p1, "Manufacturing Setup", "ORG_STRUCTURE", List.of(pdfDoc.getId()));
        AiConversationService.TurnOutcome turn1 = conversationService.sendTurn(
                p1, conv.getId(), "Generate org structure from attached SOP.", null, "PDF Proposal");
        assertThat(turn1.userMessage().getSequenceNo()).isEqualTo(1);
        assertThat(turn1.assistantMessage().getSequenceNo()).isEqualTo(2);
        assertThat(turn1.generatedVersion().getStatus()).isEqualTo(ProposalStatus.PENDING_REVIEW);
        assertThat(turn1.generatedVersion().getProposalJson()).contains("AssemblyLine");

        AiConversationService.TurnOutcome turn2 = conversationService.sendTurn(
                p1, conv.getId(), "Also include QualityAssurance", docxDoc.getId(), "Updated Proposal");
        assertThat(turn2.userMessage().getSequenceNo()).isEqualTo(3);
        assertThat(turn2.assistantMessage().getSequenceNo()).isEqualTo(4);
        assertThat(turn2.generatedVersion().getProposalJson()).contains("QualityAssurance");
        assertThat(conversationService.listMessages(p1, conv.getId())).hasSize(4);

        // 6. Strict owner isolation: admin2 in same tenant cannot view or append to admin1's conversation
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p2, null, List.of()));
        assertThatThrownBy(() -> conversationService.listMessages(p2, conv.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
