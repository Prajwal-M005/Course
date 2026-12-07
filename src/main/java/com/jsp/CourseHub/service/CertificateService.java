package com.jsp.CourseHub.service;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.jsp.CourseHub.dto.CertificateRequestDto;
import com.jsp.CourseHub.dto.CertificateResponseDto;
import com.jsp.CourseHub.dto.CourseProgressResponseDto;
import com.jsp.CourseHub.entity.Certificate;
import com.jsp.CourseHub.entity.Course;
import com.jsp.CourseHub.entity.CourseProgress;
import com.jsp.CourseHub.entity.Student;
import com.jsp.CourseHub.entity.MockTest;
import com.jsp.CourseHub.entity.MockTestAttempt;
import com.jsp.CourseHub.repository.CertificateRepository;
import com.jsp.CourseHub.repository.MockTestAttemptRepository;

@Service
public class CertificateService {

	private static final String DIRECTOR_NAME = "Prajwal M";

	@Autowired
	CertificateRepository certificateRepository;

	@Autowired
	StudentService studentService;

	@Autowired
	CourseService courseService;

	@Autowired
	CourseProgressService courseProgressService;

	@Autowired
	MockTestService mockTestService;

	@Autowired
	MockTestAttemptRepository mockTestAttemptRepository;

	public CertificateResponseDto generateCertificate(CertificateRequestDto requestDto) {
		Student student = studentService.getStudentById(requestDto.getStudentId());
		Course course = courseService.getCourseById(requestDto.getCourseId());

		CourseProgressResponseDto progress = courseProgressService.getProgress(requestDto.getStudentId(), requestDto.getCourseId());

		if (!progress.isCompleted()) {
			throw new RuntimeException("Course not completed yet. Cannot generate certificate.");
		}

		// Verify student has attended all mock tests related to the course
		List<MockTest> mockTests = mockTestService.getMockTestsByCourseId(requestDto.getCourseId());
		if (mockTests != null && !mockTests.isEmpty()) {
			List<MockTestAttempt> attempts = mockTestAttemptRepository.findByStudentId(requestDto.getStudentId());
			for (MockTest mockTest : mockTests) {
				boolean attempted = attempts.stream()
						.anyMatch(a -> a.getMockTest().getId() == mockTest.getId());
				if (!attempted) {
					throw new RuntimeException("You must attend all mock tests related to this course before generating the certificate.");
				}
			}
		}

		Optional<Certificate> existingCertificate = certificateRepository
				.findByStudentIdAndCourseId(requestDto.getStudentId(), requestDto.getCourseId());
		if (existingCertificate.isPresent()) {
			return convertToResponseDto(existingCertificate.get());
		}

		String certificateNumber = "CERT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

		Certificate certificate = new Certificate();
		certificate.setStudent(student);
		certificate.setCourse(course);
		certificate.setCertificateNumber(certificateNumber);
		certificate.setIssueDate(LocalDate.now());
		certificate.setCertificateUrl("/certificate/download/" + certificateNumber);

		Certificate savedCertificate = certificateRepository.save(certificate);

		return convertToResponseDto(savedCertificate);
	}

	public CertificateResponseDto getCertificateByNumber(String certificateNumber) {
		Certificate certificate = certificateRepository.findByCertificateNumber(certificateNumber)
				.orElseThrow(() -> new RuntimeException("Certificate not found"));
		return convertToResponseDto(certificate);
	}

	public Certificate getCertificateEntityByNumber(String certificateNumber) {
		return certificateRepository.findByCertificateNumber(certificateNumber)
				.orElseThrow(() -> new RuntimeException("Certificate not found"));
	}

	/**
	 * Renders the certificate as a PDF on the fly using PDFBox. Generating on
	 * demand (rather than writing a file to disk at issue time) avoids relying
	 * on a persistent/writable filesystem, which classpath static resources and
	 * most deployment targets don't reliably offer.
	 */
	public byte[] renderCertificatePdf(Certificate certificate) {
		try (PDDocument document = new PDDocument()) {
			PDPage page = new PDPage(new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()));
			document.addPage(page);

			float pageWidth = page.getMediaBox().getWidth();
			float pageHeight = page.getMediaBox().getHeight();

			String studentName = certificate.getStudent() != null ? certificate.getStudent().getName() : "Student";
			String courseTitle = certificate.getCourse() != null ? certificate.getCourse().getTitle() : "Course";
			String trainerName = (certificate.getCourse() != null && certificate.getCourse().getTrainer() != null)
					? certificate.getCourse().getTrainer().getName()
					: "CourseHub";
			String certificateNumber = certificate.getCertificateNumber();
			String issueDate = certificate.getIssueDate() != null
					? certificate.getIssueDate().format(DateTimeFormatter.ofPattern("dd MMMM yyyy"))
					: LocalDate.now().format(DateTimeFormatter.ofPattern("dd MMMM yyyy"));

			try (PDPageContentStream cs = new PDPageContentStream(document, page)) {
				drawCertificateWatermark(cs, pageWidth / 2, pageHeight / 2 + 5);
				cs.setStrokingColor(0.12f, 0.29f, 0.27f);
				cs.setLineWidth(2.5f);
				cs.addRect(28, 28, pageWidth - 56, pageHeight - 56);
				cs.stroke();
				cs.setStrokingColor(0.76f, 0.63f, 0.38f);
				cs.setLineWidth(1f);
				cs.addRect(38, 38, pageWidth - 76, pageHeight - 76);
				cs.stroke();
				drawCertificateCorners(cs, pageWidth, pageHeight);

				drawCentered(cs, "COURSEHUB", pageHeight - 86, 14, PDType1Font.HELVETICA_BOLD,
						pageWidth, 0.12f, 0.29f, 0.27f);
				drawRule(cs, pageWidth / 2 - 18, pageHeight - 106, 36, 3f);

				drawCentered(cs, "Certificate of Completion", pageHeight - 155, 32,
						PDType1Font.TIMES_BOLD, pageWidth, 0.12f, 0.16f, 0.15f);
				drawCentered(cs, "This is to certify that", pageHeight - 205, 13,
						PDType1Font.HELVETICA, pageWidth, 0.39f, 0.44f, 0.43f);

				drawCentered(cs, studentName, pageHeight - 252, 34,
						PDType1Font.TIMES_ITALIC, pageWidth, 0.15f, 0.61f, 0.68f);
				drawRule(cs, pageWidth / 2 - 150, pageHeight - 268, 300, 1f);

				drawCentered(cs, "has successfully completed", pageHeight - 302, 13,
						PDType1Font.HELVETICA, pageWidth, 0.39f, 0.44f, 0.43f);

				List<String> courseLines = wrapText(courseTitle, 21, PDType1Font.TIMES_BOLD, pageWidth - 180);
				float courseY = pageHeight - 344;
				for (String line : courseLines) {
					drawCentered(cs, line, courseY, 21, PDType1Font.TIMES_BOLD,
							pageWidth, 0.12f, 0.16f, 0.15f);
					courseY -= 28;
				}

				drawCentered(cs, "Awarded on " + issueDate, 207, 11,
						PDType1Font.HELVETICA, pageWidth, 0.39f, 0.44f, 0.43f);
				drawCentered(cs, "Certificate No. " + certificateNumber, 187, 9,
						PDType1Font.HELVETICA, pageWidth, 0.39f, 0.44f, 0.43f);

				drawSignature(cs, 235, 119, trainerName, "Course Trainer");
				drawSignature(cs, pageWidth - 235, 119, DIRECTOR_NAME, "Director");
				drawCentered(cs, "Verify this certificate: /certificate/verify?certificateNumber=" + certificateNumber,
						51, 8, PDType1Font.HELVETICA, pageWidth, 0.39f, 0.44f, 0.43f);
			}

			ByteArrayOutputStream out = new ByteArrayOutputStream();
			document.save(out);
			return out.toByteArray();
		} catch (Exception e) {
			throw new RuntimeException("Failed to generate certificate PDF: " + e.getMessage(), e);
		}
	}

	private void drawCentered(PDPageContentStream cs, String text, float y, float fontSize, PDFont font,
			float pageWidth, float red, float green, float blue) throws java.io.IOException {
		String safeText = sanitizePdfText(text);
		float textWidth = font.getStringWidth(safeText) / 1000 * fontSize;
		float x = (pageWidth - textWidth) / 2;
		cs.beginText();
		cs.setFont(font, fontSize);
		cs.setNonStrokingColor(red, green, blue);
		cs.newLineAtOffset(x, y);
		cs.showText(safeText);
		cs.endText();
	}

	private void drawSignature(PDPageContentStream cs, float centerX, float baselineY,
			String name, String role) throws java.io.IOException {
		String safeName = sanitizePdfText(name);
		PDFont font = PDType1Font.TIMES_ITALIC;
		float fontSize = 23;
		float textWidth = font.getStringWidth(safeName) / 1000 * fontSize;
		float x = centerX - Math.min(textWidth, 190) / 2;
		if (textWidth > 190) {
			fontSize *= 190 / textWidth;
			textWidth = 190;
			x = centerX - textWidth / 2;
		}

		cs.beginText();
		cs.setFont(font, fontSize);
		cs.setNonStrokingColor(0.15f, 0.42f, 0.48f);
		cs.newLineAtOffset(x, baselineY);
		cs.showText(safeName);
		cs.endText();

		cs.setStrokingColor(0.25f, 0.31f, 0.30f);
		cs.setLineWidth(0.8f);
		cs.moveTo(centerX - 92, baselineY - 8);
		cs.lineTo(centerX + 92, baselineY - 8);
		cs.stroke();

		cs.beginText();
		cs.setFont(PDType1Font.HELVETICA, 10);
		cs.setNonStrokingColor(0.39f, 0.44f, 0.43f);
		String safeRole = sanitizePdfText(role);
		float roleWidth = PDType1Font.HELVETICA.getStringWidth(safeRole) / 1000 * 10;
		cs.newLineAtOffset(centerX - roleWidth / 2, baselineY - 25);
		cs.showText(safeRole);
		cs.endText();
	}

	private void drawCertificateWatermark(PDPageContentStream cs, float centerX, float centerY)
			throws java.io.IOException {
		cs.setNonStrokingColor(0.96f, 0.96f, 0.94f);
		cs.moveTo(centerX, centerY + 92);
		cs.lineTo(centerX + 128, centerY + 42);
		cs.lineTo(centerX + 116, centerY - 66);
		cs.lineTo(centerX, centerY - 92);
		cs.lineTo(centerX - 116, centerY - 66);
		cs.lineTo(centerX - 128, centerY + 42);
		cs.closePath();
		cs.fill();

		cs.setStrokingColor(0.91f, 0.92f, 0.90f);
		cs.setLineWidth(3f);
		cs.moveTo(centerX, centerY - 58);
		cs.curveTo(centerX - 32, centerY - 38, centerX - 70, centerY - 40, centerX - 96, centerY - 58);
		cs.curveTo(centerX - 62, centerY - 84, centerX - 24, centerY - 85, centerX, centerY - 70);
		cs.curveTo(centerX + 24, centerY - 85, centerX + 62, centerY - 84, centerX + 96, centerY - 58);
		cs.curveTo(centerX + 70, centerY - 40, centerX + 32, centerY - 38, centerX, centerY - 58);
		cs.stroke();
	}

	private void drawCertificateCorners(PDPageContentStream cs, float pageWidth, float pageHeight)
			throws java.io.IOException {
		cs.setStrokingColor(0.15f, 0.61f, 0.68f);
		cs.setLineWidth(1.5f);
		float[][] corners = {
				{ 52, 52, 1, 1 },
				{ pageWidth - 52, 52, -1, 1 },
				{ 52, pageHeight - 52, 1, -1 },
				{ pageWidth - 52, pageHeight - 52, -1, -1 }
		};
		for (float[] corner : corners) {
			float x = corner[0];
			float y = corner[1];
			float horizontal = corner[2];
			float vertical = corner[3];
			drawCircle(cs, x + horizontal * 11, y + vertical * 11, 3);
			cs.moveTo(x, y + vertical * 30);
			cs.curveTo(x + horizontal * 3, y + vertical * 12,
					x + horizontal * 16, y + vertical * 3, x + horizontal * 30, y);
			cs.curveTo(x + horizontal * 17, y + vertical * 2,
					x + horizontal * 8, y + vertical * 11, x, y + vertical * 30);
			cs.stroke();
		}
	}

	private void drawCircle(PDPageContentStream cs, float centerX, float centerY, float radius)
			throws java.io.IOException {
		float control = radius * 0.5522848f;
		cs.moveTo(centerX + radius, centerY);
		cs.curveTo(centerX + radius, centerY + control, centerX + control, centerY + radius,
				centerX, centerY + radius);
		cs.curveTo(centerX - control, centerY + radius, centerX - radius, centerY + control,
				centerX - radius, centerY);
		cs.curveTo(centerX - radius, centerY - control, centerX - control, centerY - radius,
				centerX, centerY - radius);
		cs.curveTo(centerX + control, centerY - radius, centerX + radius, centerY - control,
				centerX + radius, centerY);
		cs.stroke();
	}

	private void drawRule(PDPageContentStream cs, float x, float y, float width, float height)
			throws java.io.IOException {
		cs.setNonStrokingColor(0.76f, 0.63f, 0.38f);
		cs.addRect(x, y, width, height);
		cs.fill();
	}

	private List<String> wrapText(String text, float fontSize, PDFont font, float maxWidth)
			throws java.io.IOException {
		String[] words = sanitizePdfText(text).trim().split("\\s+");
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();

		for (String word : words) {
			String candidate = line.length() == 0 ? word : line + " " + word;
			float candidateWidth = font.getStringWidth(candidate) / 1000 * fontSize;
			if (candidateWidth <= maxWidth) {
				line = new StringBuilder(candidate);
			} else {
				if (line.length() > 0) {
					lines.add(line.toString());
				}
				line = new StringBuilder(word);
			}
		}
		if (line.length() > 0) {
			lines.add(line.toString());
		}
		return lines.isEmpty() ? List.of("Course") : lines;
	}

	private String sanitizePdfText(String text) {
		if (text == null) {
			return "";
		}
		return text.replace("\u2013", "-")
				.replace("\u2014", "-")
				.replace("\u2018", "'")
				.replace("\u2019", "'")
				.replace("\u201c", "\"")
				.replace("\u201d", "\"")
				.replace("\u2026", "...");
	}

	private CertificateResponseDto convertToResponseDto(Certificate certificate) {
		CertificateResponseDto responseDto = new CertificateResponseDto();
		responseDto.setId(certificate.getId());
		responseDto.setCertificateNumber(certificate.getCertificateNumber());
		responseDto.setIssueDate(certificate.getIssueDate());
		responseDto.setCertificateUrl(certificate.getCertificateUrl());
		responseDto.setStudent(toStudentDto(certificate.getStudent()));
		responseDto.setCourse(toCourseDto(certificate.getCourse()));
		return responseDto;
	}

	private com.jsp.CourseHub.dto.StudentResponseDto toStudentDto(Student student) {
		if (student == null) {
			return null;
		}
		com.jsp.CourseHub.dto.StudentResponseDto dto = new com.jsp.CourseHub.dto.StudentResponseDto();
		dto.setId(student.getId());
		dto.setName(student.getName());
		dto.setEmail(student.getEmail());
		dto.setCollegeName(student.getCollegeName());
		dto.setQualification(student.getQualification());
		dto.setVerified(student.isVerified());
		return dto;
	}

	private com.jsp.CourseHub.dto.CourseResponseDto toCourseDto(Course course) {
		if (course == null) {
			return null;
		}
		com.jsp.CourseHub.dto.CourseResponseDto dto = new com.jsp.CourseHub.dto.CourseResponseDto();
		dto.setId(course.getId());
		dto.setTitle(course.getTitle());
		dto.setDiscription(course.getDiscription());
		dto.setPrice(course.getPrice());
		dto.setDuration(course.getDuration());
		dto.setCreatedDate(course.getCreatedDate());
		return dto;
	}
}
