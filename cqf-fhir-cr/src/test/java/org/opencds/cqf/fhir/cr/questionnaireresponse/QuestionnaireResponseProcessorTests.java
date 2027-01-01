package org.opencds.cqf.fhir.cr.questionnaireresponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencds.cqf.fhir.cr.questionnaireresponse.TestQuestionnaireResponse.given;

import ca.uhn.fhir.context.FhirContext;
import java.util.List;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Questionnaire;
import org.hl7.fhir.r4.model.Questionnaire.QuestionnaireItemComponent;
import org.hl7.fhir.r4.model.Questionnaire.QuestionnaireItemType;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.QuestionnaireResponse.QuestionnaireResponseItemComponent;
import org.hl7.fhir.r4.model.Reference;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.questionnaireresponse.extract.ExtractProcessor;
import org.opencds.cqf.fhir.utility.BundleHelper;
import org.opencds.cqf.fhir.utility.Constants;
import org.opencds.cqf.fhir.utility.Ids;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

@SuppressWarnings("squid:S2699")
class QuestionnaireResponseProcessorTests {
    private final FhirContext fhirContextR4 = FhirContext.forR4Cached();
    private final FhirContext fhirContextR5 = FhirContext.forR5Cached();

    private void testExtract(FhirContext fhirContext, String path, String questionnaireResponse) {
        given().repositoryFor(fhirContext, path)
                .when()
                .questionnaireResponseId(questionnaireResponse)
                .extract()
                .isEqualsToExpected(Ids.newId(fhirContext, "Bundle", "extract-" + questionnaireResponse));
    }

    @Test
    void processors() {
        var bundle = given().repositoryFor(fhirContextR4, "r4")
                .extractProcessor(new ExtractProcessor())
                .when()
                .questionnaireResponseId("QRSharonDecision")
                .extract()
                .getBundle();
        assertNotNull(bundle);
    }

    @Test
    void test() {
        testExtract(fhirContextR4, "r4", "QRSharonDecision");
        testExtract(fhirContextR5, "r5", "QRSharonDecision");
    }

    @Test
    void extractNoQuestionnaireReferenceThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            testExtract(fhirContextR4, "r4", "mypain-no-url");
        });
    }

    @Test
    void isSubjectExtension() {
        testExtract(fhirContextR4, "r4", "sdc-profile-example-multi-subject");
        testExtract(fhirContextR5, "r5", "sdc-profile-example-multi-subject");
    }

    @Test
    void definitionBasedExtraction() {
        var questionnaireResponseId = "OutpatientPriorAuthorizationRequest-OPA-Patient1";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(4);
    }

    @Test
    void nestedDefinitionBasedExtraction() {
        var questionnaireResponseId = "cc-screening-pathway-definition-answers";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(3);
    }

    @Test
    void therapyMonitoringRecommendation() {
        var questionnaireResponseId = "TherapyMonitoringRecommendation";
        var result = given().repositoryFor(fhirContextR4, "r4")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(2)
                .getBundle();
        var resources = BundleHelper.getEntryResources(result);
        var obs1 = (Observation) resources.get(0);
        var obs2 = (Observation) resources.get(1);
        assertTrue(obs1.hasCode());
        assertTrue(obs1.hasStatus());
        assertTrue(obs1.hasValueCodeableConcept());
        assertTrue(obs2.hasCode());
        assertTrue(obs2.hasStatus());
        assertTrue(obs2.hasValueDateTimeType());
    }

    @Test
    void extractWithHiddenItems() {
        var questionnaireResponseId = "sigmoidoscopy-complication-casefeature-definition";
        var result = given().repositoryFor(fhirContextR4, "r4")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(1)
                .getBundle();
        var resources = BundleHelper.getEntryResources(result);
        var obs = (Observation) resources.get(0);
        assertTrue(obs.hasCode());
        assertTrue(obs.hasValueBooleanType());
    }

    @Test
    void extractWithQuestionnaireUnitExt() {
        var questionnaireResponseId = "NumericExtract";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(2);
        given().repositoryFor(fhirContextR5, "r5")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(2);
    }

    @Test
    void definitionExtractAtRoot() {
        var questionnaireResponseId = "definition-OPA-Patient1";
        var bundle = given().repositoryFor(fhirContextR4, "r4")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(1)
                .getBundle();
        var organization = (Organization) BundleHelper.getEntryResourceFirstRep(bundle);
        assertNotNull(organization);
        assertEquals("extract-%s".formatted(questionnaireResponseId), organization.getIdPart());
        assertEquals("Acme Clinic", organization.getName());
    }

    @Test
    void definitionExtractWithProfileWithSlices() {
        var questionnaireResponseId = "extract-defn-walkthrough-10";
        var bundle = given().repositoryFor(fhirContextR4, "r4")
                .when()
                .questionnaireResponseId(questionnaireResponseId)
                .extract()
                .hasEntry(1)
                .getBundle();
        var patient = (Patient) BundleHelper.getEntryResourceFirstRep(bundle);
        assertNotNull(patient);
        assertEquals("test", patient.getNameFirstRep().getGiven().get(0).getValue());
        assertEquals("test2", patient.getNameFirstRep().getGiven().get(1).getValue());
        assertEquals("family", patient.getNameFirstRep().getFamily());
        assertEquals("1912-12-12", patient.getBirthDateElement().getValueAsString());
        assertEquals("male", patient.getGender().toCode());
        assertEquals("123", patient.getIdentifierFirstRep().getValue());
        assertEquals("official", patient.getIdentifierFirstRep().getUse().toCode());
        assertEquals(
                "https://standards.digital.health.nz/ns/nhi-id",
                patient.getIdentifierFirstRep().getSystem());
        assertEquals(
                "dasdasd",
                ((CodeableConcept) patient.getExtensionByUrl("http://hl7.org.nz/fhir/StructureDefinition/dhb")
                                .getValue())
                        .getText());
    }

    @Test
    void observationExtractCategoryFromQuestionnaire() {
        var categorySystem = "http://terminology.hl7.org/CodeSystem/observation-category";
        var questionnaire = new Questionnaire();
        questionnaire.setId("vitals-category-test");
        questionnaire.setUrl("http://example.org/Questionnaire/vitals-category-test");
        questionnaire.addExtension(observationExtractCategory(categorySystem, "vital-signs"));
        questionnaire.addItem(integerItem("heart-rate", "8867-4"));
        var respRate = integerItem("resp-rate", "9279-1");
        respRate.addExtension(observationExtractCategory(categorySystem, "vital-signs"));
        respRate.addExtension(observationExtractCategory(categorySystem, "exam"));
        questionnaire.addItem(respRate);
        var labs = questionnaire.addItem().setLinkId("labs").setType(QuestionnaireItemType.GROUP);
        labs.addExtension(observationExtractCategory(categorySystem, "laboratory"));
        labs.addItem(integerItem("glucose", "2339-0"));

        var questionnaireResponse = new QuestionnaireResponse();
        questionnaireResponse.setId("vitals-category-test-response");
        questionnaireResponse.setQuestionnaire(questionnaire.getUrl());
        questionnaireResponse.setSubject(new Reference("Patient/example"));
        questionnaireResponse.addItem(integerAnswer("heart-rate", 72));
        questionnaireResponse.addItem(integerAnswer("resp-rate", 16));
        questionnaireResponse.addItem().setLinkId("labs").addItem(integerAnswer("glucose", 90));

        var bundle = given().repository(new InMemoryFhirRepository(fhirContextR4))
                .when()
                .questionnaireResponse(questionnaireResponse)
                .questionnaire(questionnaire)
                .extract()
                .hasEntry(3)
                .getBundle();
        var observations = BundleHelper.getEntryResources(bundle).stream()
                .map(Observation.class::cast)
                .toList();
        assertEquals(List.of("vital-signs"), categoryCodes(observations.get(0)));
        assertEquals(List.of("vital-signs", "exam"), categoryCodes(observations.get(1)));
        assertEquals(List.of("laboratory"), categoryCodes(observations.get(2)));
        assertEquals(
                categorySystem,
                observations.get(0).getCategoryFirstRep().getCodingFirstRep().getSystem());
    }

    private static Extension observationExtractCategory(String system, String code) {
        return new Extension(
                Constants.SDC_QUESTIONNAIRE_OBSERVATION_EXTRACT_CATEGORY,
                new CodeableConcept(new Coding(system, code, null)));
    }

    private static QuestionnaireItemComponent integerItem(String linkId, String loincCode) {
        return new QuestionnaireItemComponent()
                .setLinkId(linkId)
                .setType(QuestionnaireItemType.INTEGER)
                .addCode(new Coding("http://loinc.org", loincCode, null));
    }

    private static QuestionnaireResponseItemComponent integerAnswer(String linkId, int value) {
        var item = new QuestionnaireResponseItemComponent().setLinkId(linkId);
        item.addAnswer().setValue(new IntegerType(value));
        return item;
    }

    private static List<String> categoryCodes(Observation observation) {
        return observation.getCategory().stream()
                .map(category -> category.getCodingFirstRep().getCode())
                .toList();
    }
}
