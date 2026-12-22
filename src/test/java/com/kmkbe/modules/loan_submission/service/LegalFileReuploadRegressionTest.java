package com.kmkbe.modules.loan_submission.service;

import com.kmkbe.core.domain.constant.AuditAction;
import com.kmkbe.core.domain.dto.LegalFileDto;
import com.kmkbe.core.domain.entity.LegalFile;
import com.kmkbe.core.domain.entity.MstFileType;
import com.kmkbe.core.domain.repository.*;
import com.kmkbe.core.service.FileStorageService;
import com.kmkbe.modules.common.service.AuditTrailService;
import com.kmkbe.modules.customer.model.entity.Customer;
import com.kmkbe.modules.customer.repository.CustomerRepository;
import com.kmkbe.modules.remote.service.CustomerRemoteService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Regresi: reupload dokumen yang sudah ada gagal 500 di prod (22-12-2026)
 * karena LegalFile lama dihapus lalu objek baru disimpan dengan file_id lama
 * (Hibernate 6.6 → StaleObjectStateException).
 */
@ExtendWith(MockitoExtension.class)
class LegalFileReuploadRegressionTest {

  @Mock private LegalFileRepository legalFileRepository;
  @Mock private FileStorageService fileStorageService;

  @Mock private AgreementFileRepository agreementFileRepository;
  @Mock private MstFileTypeRepository mstFileTypeRepository;
  @Mock private LegalFileService legalFileServiceMock;
  @Mock private CustomerRemoteService customerRemoteService;
  @Mock private CustomerRepository customerRepository;
  @Mock private FinancingHdrRepository financingHdrRepository;
  @Mock private DokumentHistoryUploadRepository dokumentHistoryUploadRepository;
  @Mock private AuditTrailService auditTrailService;
  @Mock private com.kmkbe.core.security.CurrentUserService currentUserService;

  private static MockHttpServletRequest request() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setServerName("localhost");
    request.setRequestURI("/api/v1/loan-submissions/documents/requirement/upload");
    return request;
  }

  private DocumentService documentService() {
    return new DocumentService(
      agreementFileRepository, mstFileTypeRepository, legalFileRepository, fileStorageService,
      legalFileServiceMock, customerRemoteService, customerRepository, financingHdrRepository,
      dokumentHistoryUploadRepository, auditTrailService, currentUserService);
  }

  @Test
  void reuploadUpdatesExistingRowInsteadOfDeleteAndReinsert() throws Exception {
    LegalFileService service = new LegalFileService(legalFileRepository, fileStorageService);
    Customer customer = Customer.builder().custCode(UUID.randomUUID()).custName("Debitur").build();
    MstFileType fileType = MstFileType.builder().fileTypeCode("A023").build();
    LocalDateTime createdAt = LocalDateTime.of(2026, 12, 18, 8, 47);
    LegalFile existing = LegalFile.builder()
      .fileId(250L).custCode(customer).fileTypeCode(fileType)
      .fileName("lama.pdf").filePath("x/loan_submission/lama.pdf")
      .usrCrt("Pembuat").dtmCrt(createdAt).build();
    when(legalFileRepository.findByCustCodeAndFileTypeCodeAndFinancingHdrIsNull(customer, fileType))
      .thenReturn(Optional.of(existing));
    MockMultipartFile file = new MockMultipartFile("file", "baru.pdf", "application/pdf", "%PDF".getBytes());

    LegalFileDto dto = service.create(request(), customer, fileType, file, "x/loan_submission/baru.pdf", "baru.pdf");

    verify(legalFileRepository, never()).delete(any(LegalFile.class));
    verify(legalFileRepository).save(same(existing));
    assertThat(existing.getFileId()).isEqualTo(250L);
    assertThat(existing.getFileName()).isEqualTo("baru.pdf");
    assertThat(existing.getFilePath()).isEqualTo("x/loan_submission/baru.pdf");
    assertThat(existing.getUsrCrt()).isEqualTo("Pembuat");
    assertThat(existing.getDtmCrt()).isEqualTo(createdAt);
    assertThat(dto.getFileUrl()).contains("/api/v1/documents/download/loan/250");
  }

  @Test
  void firstUploadCreatesNewRow() throws Exception {
    LegalFileService service = new LegalFileService(legalFileRepository, fileStorageService);
    Customer customer = Customer.builder().custCode(UUID.randomUUID()).custName("Debitur").build();
    MstFileType fileType = MstFileType.builder().fileTypeCode("A023").build();
    when(legalFileRepository.findByCustCodeAndFileTypeCodeAndFinancingHdrIsNull(customer, fileType))
      .thenReturn(Optional.empty());
    MockMultipartFile file = new MockMultipartFile("file", "baru.pdf", "application/pdf", "%PDF".getBytes());

    service.create(request(), customer, fileType, file, "x/loan_submission/baru.pdf", "baru.pdf");

    ArgumentCaptor<LegalFile> saved = ArgumentCaptor.forClass(LegalFile.class);
    verify(legalFileRepository).save(saved.capture());
    assertThat(saved.getValue().getFileId()).isNull();
    assertThat(saved.getValue().getCustCode()).isSameAs(customer);
    assertThat(saved.getValue().getFileTypeCode()).isSameAs(fileType);
    assertThat(saved.getValue().getUsrCrt()).isEqualTo("Debitur");
  }

  @Test
  void auditKeepsPreviousFileDataWhenSameRowIsUpdated() throws Exception {
    String bouwheer = UUID.randomUUID().toString();
    Customer customer = Customer.builder().custCode(UUID.randomUUID()).custName("Debitur").bouwheer(bouwheer).build();
    MstFileType fileType = MstFileType.builder().fileTypeCode("A023").fileTypeName("NPWP").build();
    LegalFile existing = LegalFile.builder().fileId(250L).custCode(customer).fileTypeCode(fileType)
      .fileName("lama.pdf").filePath("x/loan_submission/lama.pdf").build();
    MockMultipartFile file = new MockMultipartFile("file", "baru.pdf", "application/pdf", "%PDF".getBytes());
    LegalFileDto dto = new LegalFileDto();
    dto.setFileId(250L);
    dto.setFileName("baru.pdf");

    when(mstFileTypeRepository.findByFileTypeCodeAndBouwheerCode("A023", UUID.fromString(bouwheer))).thenReturn(Optional.of(fileType));
    when(legalFileServiceMock.fetchByMstFileTypeAndCust(customer, fileType)).thenReturn(existing);
    when(fileStorageService.save(any(), anyString(), anyString(), isNull())).thenReturn("x/loan_submission/baru.pdf");
    when(legalFileServiceMock.create(any(), any(), any(), any(), anyString(), anyString())).thenAnswer(inv -> {
      existing.setFileName("baru.pdf"); // create() memperbarui entity yang sama
      return dto;
    });

    documentService().uploadLoanDocument(request(), customer, file, "A023");

    ArgumentCaptor<Object> before = ArgumentCaptor.forClass(Object.class);
    verify(auditTrailService).recordEvent(eq("DOCUMENT"), eq(AuditAction.UPLOAD), eq("LegalFile"), eq(250L), before.capture(), any());
    assertThat(before.getValue().toString()).contains("fileName=lama.pdf");
  }

  @Test
  void storedFileIsRemovedWhenDatabaseSaveFails() throws Exception {
    String bouwheer = UUID.randomUUID().toString();
    Customer customer = Customer.builder().custCode(UUID.randomUUID()).custName("Debitur").bouwheer(bouwheer).build();
    MstFileType fileType = MstFileType.builder().fileTypeCode("A023").build();
    MockMultipartFile file = new MockMultipartFile("file", "baru.pdf", "application/pdf", "%PDF".getBytes());

    when(mstFileTypeRepository.findByFileTypeCodeAndBouwheerCode("A023", UUID.fromString(bouwheer))).thenReturn(Optional.of(fileType));
    when(fileStorageService.save(any(), anyString(), anyString(), isNull())).thenReturn("x/loan_submission/baru.pdf");
    when(legalFileServiceMock.create(any(), any(), any(), any(), anyString(), anyString()))
      .thenThrow(new ObjectOptimisticLockingFailureException(LegalFile.class, 250L));

    assertThatThrownBy(() -> documentService().uploadLoanDocument(request(), customer, file, "A023"))
      .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    verify(fileStorageService).delete("x/loan_submission/baru.pdf", null);
  }
}
