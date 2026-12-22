package org.opencds.cqf.fhir.cr.plandefinition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.opencds.cqf.fhir.cr.plandefinition.TestPlanDefinition.CLASS_PATH;
import static org.opencds.cqf.fhir.cr.plandefinition.TestPlanDefinition.given;
import static org.opencds.cqf.fhir.test.Resources.getResourcePath;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import java.nio.file.Path;
import java.util.List;
import org.hl7.fhir.r4.model.ActivityDefinition;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.CanonicalType;
import org.hl7.fhir.r4.model.CarePlan;
import org.hl7.fhir.r4.model.Claim;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.CommunicationRequest;
import org.hl7.fhir.r4.model.Coverage;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.PlanDefinition;
import org.hl7.fhir.r4.model.Questionnaire;
import org.hl7.fhir.r4.model.Questionnaire.QuestionnaireItemType;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.RequestGroup;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.CrSettings;
import org.opencds.cqf.fhir.cr.activitydefinition.apply.IRequestResolverFactory;
import org.opencds.cqf.fhir.cr.common.DataRequirementsProcessor;
import org.opencds.cqf.fhir.cr.common.PackageProcessor;
import org.opencds.cqf.fhir.cr.plandefinition.apply.ApplyProcessor;
import org.opencds.cqf.fhir.utility.BundleHelper;
import org.opencds.cqf.fhir.utility.Ids;
import org.opencds.cqf.fhir.utility.monad.Eithers;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;

@SuppressWarnings({"squid:S2699", "UnstableApiUsage"})
class PlanDefinitionProcessorTests {
    private final FhirContext fhirContextDstu3 = FhirContext.forDstu3Cached();
    private final FhirContext fhirContextR4 = FhirContext.forR4Cached();
    private final FhirContext fhirContextR5 = FhirContext.forR5Cached();

    @Test
    void defaultSettings() {
        var repository =
                new IgRepository(fhirContextR4, Path.of(getResourcePath(this.getClass()) + "/" + CLASS_PATH + "/r4"));
        var processor = new PlanDefinitionProcessor(repository);
        assertNotNull(processor.settings());
    }

    @Test
    void processor() {
        var repository =
                new IgRepository(fhirContextR5, Path.of(getResourcePath(this.getClass()) + "/" + CLASS_PATH + "/r5"));
        var activityProcessor = new org.opencds.cqf.fhir.cr.activitydefinition.apply.ApplyProcessor(
                repository, IRequestResolverFactory.getDefault(FhirVersionEnum.R5));
        var packageProcessor = new PackageProcessor(repository);
        var dataRequirementsProcessor = new DataRequirementsProcessor(repository);
        var requestResolverFactory = IRequestResolverFactory.getDefault(FhirVersionEnum.R5);
        var processor = new PlanDefinitionProcessor(
                repository,
                CrSettings.getDefault(),
                requestResolverFactory,
                List.of(
                        new ApplyProcessor(repository, activityProcessor),
                        packageProcessor,
                        dataRequirementsProcessor,
                        activityProcessor));
        assertNotNull(processor.settings());
        var result = processor.apply(
                Eithers.forMiddle3(Ids.newId(repository.fhirContext(), "PlanDefinition", "DischargeInstructionsPlan")),
                "Patient1",
                "Encounter1",
                "Practitioner1",
                "Organization1",
                null,
                null,
                null,
                null,
                null);
        assertNotNull(result);
    }

    @Test
    void applyNoSubjectThrowsException() {
        var planDefinitionID = "hello-world-patient-view";
        var when = given().repositoryFor(fhirContextR4, "r4").when().planDefinitionId(planDefinitionID);
        assertThrows(IllegalArgumentException.class, when::thenApply);
    }

    @Test
    void childRoutineVisitDstu3() {
        var planDefinitionID = "ChildRoutineVisit-PlanDefinition-1.0.0";
        var patientID = "Patient/ChildRoutine-Reportable";
        var data = "dstu3/child-routine-visit/child_routine_visit_patient.json";
        var content = "dstu3/child-routine-visit/child_routine_visit_plan_definition.json";
        given().repositoryFor(fhirContextDstu3, "dstu3")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApply()
                .isEqualsTo("dstu3/child-routine-visit/child_routine_visit_careplan.json");
    }

    @Test
    void childRoutineVisitR4() {
        var planDefinitionID = "ChildRoutineVisit-PlanDefinition-1.0.0";
        var patientID = "Patient/ChildRoutine-Reportable";
        var data = "r4/child-routine-visit/child_routine_visit_patient.json";
        var content = "r4/child-routine-visit/child_routine_visit_plan_definition.json";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApply()
                .isEqualsTo("r4/child-routine-visit/child_routine_visit_careplan.json");
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApplyR5()
                .isEqualsTo("r4/child-routine-visit/child_routine_visit_bundle.json");
    }

    @Test
    void childRoutineVisitR5() {
        var planDefinitionID = "ChildRoutineVisit-PlanDefinition-1.0.0";
        var patientID = "Patient/ChildRoutine-Reportable";
        var data = "r5/child-routine-visit/child_routine_visit_patient.json";
        var content = "r5/child-routine-visit/child_routine_visit_plan_definition.json";
        given().repositoryFor(fhirContextR5, "r5")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApplyR5()
                .isEqualsTo("r5/child-routine-visit/child_routine_visit_bundle.json");
    }

    @Test
    void ancVisitContainedActivityDefinition() {
        var planDefinitionID = "AncVisit-PlanDefinition";
        var patientID = "Patient/TEST_PATIENT";
        var data = "r4/anc-visit/anc_visit_patient.json";
        var content = "r4/anc-visit/anc_visit_plan_definition.json";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApply()
                .isEqualsTo("r4/anc-visit/anc_visit_careplan.json");
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApplyR5()
                .isEqualsTo("r4/anc-visit/anc_visit_bundle.json");
    }

    @Test
    void ancdt17() {
        var planDefinitionId = "ANCDT17";
        var patientId = "Patient/5946f880-b197-400b-9caa-a3c661d23041";
        var encounterId = "Encounter/helloworld-patient-1-encounter-1";
        var repository = new IgRepository(
                fhirContextR4, Path.of(getResourcePath(this.getClass()) + "/" + CLASS_PATH + "/r4/anc-dak"));
        var parameters = org.opencds.cqf.fhir.utility.r4.Parameters.parameters(
                org.opencds.cqf.fhir.utility.r4.Parameters.part("encounter", "helloworld-patient-1-encounter-1"));
        given().repository(repository)
                .when()
                .planDefinitionId(planDefinitionId)
                .subjectId(patientId)
                .encounterId(encounterId)
                .parameters(parameters)
                .thenApply()
                .isEqualsTo(new org.hl7.fhir.r4.model.IdType("CarePlan", planDefinitionId));
        given().repository(repository)
                .when()
                .planDefinitionId(planDefinitionId)
                .subjectId(patientId)
                .encounterId(encounterId)
                .parameters(parameters)
                .thenApplyR5()
                .isEqualsTo(new org.hl7.fhir.r4.model.IdType("Bundle", planDefinitionId));
    }

    @Test
    void ancdt17WithElm() {
        var patientId = "Patient/5946f880-b197-400b-9caa-a3c661d23041";
        var encounterId = "Encounter/ANCDT17-encounter";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId("ANCDT17")
                .subjectId(patientId)
                .encounterId(encounterId)
                .useServerData(false)
                .data("r4/anc-dak/data-bundle.json")
                .content("r4/anc-dak/content-bundle.json")
                .terminology("r4/anc-dak/terminology-bundle.json")
                .parameters(org.opencds.cqf.fhir.utility.r4.Parameters.parameters(
                        org.opencds.cqf.fhir.utility.r4.Parameters.part("encounter", "ANCDT17-encounter")))
                .thenApply()
                .isEqualsTo("r4/anc-dak/output-careplan.json");
    }

    @Test
    void fhirPath() {
        var planDefinitionID = "DischargeInstructionsPlan";
        var patientID = "Patient/Patient1";
        var practitionerID = "Practitioner/Practitioner1";
        var data = "r4/input/tests/Bundle-DischargeInstructions-Patient-Data.json";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .practitionerId(practitionerID)
                .additionalData(data)
                .thenApplyR5()
                .hasCommunicationRequestPayload();
    }

    @Test
    void helloWorld() {
        var planDefinitionID = "hello-world-patient-view";
        var patientID = "helloworld-patient-1";
        var encounterID = "helloworld-patient-1-encounter-1";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .encounterId(encounterID)
                .thenApply()
                .isEqualsTo(new org.hl7.fhir.r4.model.IdType("CarePlan", planDefinitionID));
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .encounterId(encounterID)
                .thenApplyR5()
                .isEqualsTo(new org.hl7.fhir.r4.model.IdType("Bundle", planDefinitionID));
    }

    @Test
    void opioidRec10PatientView() {
        var planDefinitionID = "opioidcds-10-patient-view";
        var patientID = "example-rec-10-patient-view-POS-Cocaine-drugs";
        var encounterID = "example-rec-10-patient-view-POS-Cocaine-drugs-prefetch";
        given().repositoryForWithDataDateRolling(fhirContextR4, "r4/opioid-Rec10-patient-view")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .encounterId(encounterID)
                .thenApply()
                .isEqualsTo(new org.hl7.fhir.r4.model.IdType("CarePlan", planDefinitionID));
        given().repositoryForWithDataDateRolling(fhirContextR4, "r4/opioid-Rec10-patient-view")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .encounterId(encounterID)
                .thenApplyR5()
                .isEqualsTo(new org.hl7.fhir.r4.model.IdType("Bundle", planDefinitionID));
    }

    @Test
    void cdsHooksMultipleActions() {
        var planDefinitionID = "CdsHooksMultipleActions-PlanDefinition-1.0.0";
        var patientID = "patient-CdsHooksMultipleActions";
        var data = "r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_patient_data.json";
        var content = "r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_plan_definition.json";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApply()
                .isEqualsTo("r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_careplan.json");
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .data(data)
                .content(content)
                .terminology(content)
                .thenApplyR5()
                .isEqualsTo("r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_bundle.json");
    }

    @Test
    void testPrefetchData() {
        var planDefinitionID = "CdsHooksMultipleActions-PlanDefinition-1.0.0";
        var patientID = "patient-CdsHooksMultipleActions";
        var data = "r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_patient_data.json";
        var content = "r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_plan_definition.json";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .prefetchData("patient", data)
                .content(content)
                .terminology(content)
                .thenApply()
                .isEqualsTo("r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_careplan.json");
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .prefetchData("patient", data)
                .content(content)
                .terminology(content)
                .thenApplyR5()
                .isEqualsTo("r4/cds-hooks-multiple-actions/cds_hooks_multiple_actions_bundle.json");
    }

    @Test
    void multipleActionsUsingSameActivity() {
        var planDefinitionID = "multi-action-activity";
        var patientID = "OPA-Patient1";
        var result = given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .thenApplyR5()
                .generatedBundle;
        var resources = BundleHelper.getEntryResources(result);
        var resource1 = (org.hl7.fhir.r4.model.CommunicationRequest) resources.get(1);
        var resource2 = (org.hl7.fhir.r4.model.CommunicationRequest) resources.get(2);
        assertNotNull(resource1);
        assertNotNull(resource2);
        assertNotEquals(resource1.getId(), resource2.getId());
    }

    @Test
    void nestedActivity() {
        var planDefinitionID = "NestedActivity";
        var patientID = "Patient/Patient1";
        var practitionerID = "Practitioner/Practitioner1";
        var data = "r4/input/tests/Bundle-DischargeInstructions-Patient-Data.json";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .practitionerId(practitionerID)
                .additionalData(data)
                .thenApply()
                .hasCommunicationRequestPayload();
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .practitionerId(practitionerID)
                .additionalData(data)
                .thenApplyR5()
                .hasCommunicationRequestPayload();
    }

    @Test
    void questionnaireTask() {
        var planDefinitionID = "prepopulate";
        var patientID = "OPA-Patient1";
        var parameters = org.opencds.cqf.fhir.utility.r4.Parameters.parameters(
                org.opencds.cqf.fhir.utility.r4.Parameters.stringPart("ClaimId", "OPA-Claim1"));
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .parameters(parameters)
                .thenApplyR5()
                .isEqualsTo(new org.hl7.fhir.r4.model.IdType("Bundle", "prepopulate"));
    }

    @Test
    void generateQuestionnaireR4() {
        var repository =
                new IgRepository(fhirContextR4, Path.of(getResourcePath(this.getClass()) + "/" + CLASS_PATH + "/r4"));
        var claim = repository.read(Claim.class, new IdType("Claim/OPA-Claim1"));
        var planDefinitionID = "generate-questionnaire";
        var patientID = "OPA-Patient1";
        var parameters = org.opencds.cqf.fhir.utility.r4.Parameters.parameters(
                org.opencds.cqf.fhir.utility.r4.Parameters.part("Claim", claim));
        var questionnaireResponse = (QuestionnaireResponse) given().repository(repository)
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .parameters(parameters)
                .thenApplyR5()
                .hasEntry(4)
                .hasQuestionnaire(true)
                .hasQuestionnaireResponse(true)
                .hasQuestionnaireResponseItemValue("1.1", "Claim/OPA-Claim1")
                .hasQuestionnaireResponseItemValue("2.1", "Acme Clinic")
                .hasQuestionnaireResponseItemValue("2.2.1", "1407071236")
                .hasQuestionnaireResponseItemValue("3.4.1", "12345")
                .hasQuestionnaireResponseItemValue("4.1.1", "1245319599")
                .hasQuestionnaireResponseItemValue("4.2.1", "456789")
                .questionnaireResponse
                .get();
        var bundle = new Bundle().addEntry(new BundleEntryComponent().setResource(questionnaireResponse));
        bundle.setIdElement(new IdType().setValue("bundle").withResourceType("Bundle"));
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .parameters(parameters)
                .additionalData(bundle)
                .thenApplyR5()
                .hasEntry(4)
                .hasQuestionnaire(true)
                .hasQuestionnaireResponse(true);
    }

    @Test
    void generateQuestionnaireSleepStudy() {
        var repository = new IgRepository(
                fhirContextR4, Path.of(getResourcePath(this.getClass()) + "/" + CLASS_PATH + "/r4/pa-aslp"));
        var sleepStudy = repository.read(ServiceRequest.class, new IdType("ServiceRequest/SleepStudy"));
        var sleepStudy2 = repository.read(ServiceRequest.class, new IdType("ServiceRequest/SleepStudy2"));
        var coverage = repository.read(Coverage.class, new IdType("Coverage/positive"));
        var planDefinitionID = "ASLPA1";
        var patientID = "positive";
        var parameters = org.opencds.cqf.fhir.utility.r4.Parameters.parameters(
                org.opencds.cqf.fhir.utility.r4.Parameters.part("ServiceRequest", sleepStudy),
                org.opencds.cqf.fhir.utility.r4.Parameters.part("ServiceRequest", sleepStudy2),
                org.opencds.cqf.fhir.utility.r4.Parameters.part("Coverage", coverage));
        var questionnaireResponse = (QuestionnaireResponse) given().repository(repository)
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .parameters(parameters)
                .thenApplyR5()
                .hasEntry(3)
                .hasQuestionnaire(true)
                .hasQuestionnaireResponse(true)
                .questionnaireResponse
                .get();
        questionnaireResponse.getItem().forEach(responseItem -> {
            assertNotNull(responseItem);
            assertEquals("Input Text Test", responseItem.getText());
            assertTrue(responseItem.getItem().get(0).hasAnswer());
            assertTrue(List.of("ASLP.A1.DE2", "ASLP.A1.DE14")
                    .contains(((Coding) responseItem
                                    .getItem()
                                    .get(0)
                                    .getAnswerFirstRep()
                                    .getValue())
                            .getCode()));
            assertTrue(responseItem.getItem().get(1).hasAnswer());
        });
    }

    @Test
    void generateQuestionnaireWithGroupedItem() {
        var planDefinitionId = "generate-questionnaire-group";
        var patientId = "OPA-Patient1";
        var questionnaire = (Questionnaire) given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionId)
                .subjectId(patientId)
                .thenApplyR5()
                .hasQuestionnaire(true)
                .questionnaire
                .get();
        var groupItem = questionnaire.getItemFirstRep();
        assertEquals(QuestionnaireItemType.GROUP, groupItem.getType());
        assertEquals("1", groupItem.getLinkId());
        assertEquals("Grouped Items", groupItem.getText());
        assertEquals(2, groupItem.getItem().size());
        groupItem.getItem().forEach(item -> assertTrue(item.hasLinkId()));
    }

    @Test
    void generateQuestionnaireR5() {
        var planDefinitionID = "generate-questionnaire";
        var patientID = "OPA-Patient1";
        var parameters = org.opencds.cqf.fhir.utility.r5.Parameters.parameters(
                org.opencds.cqf.fhir.utility.r5.Parameters.stringPart("ClaimId", "OPA-Claim1"));
        given().repositoryFor(fhirContextR5, "r5")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .parameters(parameters)
                .thenApplyR5()
                .hasEntry(4)
                .hasQuestionnaire(true)
                .hasQuestionnaireResponse(true);
    }

    @Test
    void noUrl_DoesNotGenerate() {
        var planDefinitionID = "no-url";
        var patientID = "OPA-Patient1";
        var parameters = org.opencds.cqf.fhir.utility.r5.Parameters.parameters(
                org.opencds.cqf.fhir.utility.r5.Parameters.stringPart("ClaimId", "OPA-Claim1"));
        given().repositoryFor(fhirContextR5, "r5")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .parameters(parameters)
                .thenApplyR5()
                .hasEntry(2)
                .hasQuestionnaire(false)
                .hasQuestionnaireResponse(false);
    }

    @Test
    void packageDstu3() {
        given().repositoryFor(fhirContextDstu3, "dstu3")
                .when()
                .planDefinitionId("generate-questionnaire")
                .thenPackage()
                .hasEntry(9);

        given().repositoryFor(fhirContextDstu3, "dstu3")
                .when()
                .planDefinitionId("DischargeInstructionsPlan")
                .thenPackage()
                .hasEntry(1);
    }

    @Test
    void packageR4() {
        given().repositoryFor(fhirContextR4, "r4/pa-aslp")
                .when()
                .planDefinitionId("ASLPA1")
                .thenPackage()
                .hasEntry(20);

        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId("DischargeInstructionsPlan")
                .isPut(Boolean.TRUE)
                .thenPackage()
                .hasEntry(2);
    }

    @Test
    void packageR5() {
        given().repositoryFor(fhirContextR5, "r5")
                .when()
                .planDefinitionId("generate-questionnaire")
                .thenPackage()
                .hasEntry(10);

        given().repositoryFor(fhirContextR5, "r5")
                .when()
                .planDefinitionId("DischargeInstructionsPlan")
                .isPut(Boolean.TRUE)
                .thenPackage()
                .hasEntry(2);
    }

    @Test
    void nestedDefinitionErrorShouldReturnOperationOutcome() {
        var planDefinitionID = "test-nested-error-1";
        var patientID = "helloworld-patient-1";
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId(planDefinitionID)
                .subjectId(patientID)
                .thenApplyR5()
                .hasEntry(2)
                .entryHasOperationOutcome(1);
    }

    @Test
    void dataRequirementsDstu3() {
        given().repositoryFor(fhirContextDstu3, "dstu3")
                .when()
                .planDefinitionId("route-one")
                .thenDataRequirements()
                .hasDataRequirements(22);
    }

    @Test
    void dataRequirementsR4() {
        given().repositoryFor(fhirContextR4, "r4")
                .when()
                .planDefinitionId("route-one")
                .thenDataRequirements()
                .hasDataRequirements(12);
    }

    @Test
    void dataRequirementsR5() {
        given().repositoryFor(fhirContextR5, "r5")
                .when()
                .planDefinitionId("route-one")
                .thenDataRequirements()
                .hasDataRequirements(13);
    }

    @Test
    void applyContainsARequestForEachActionThatUsesTheSameActivityDefinition() {
        var activityDefinition = new ActivityDefinition()
                .setUrl("http://test.fhir.org/fhir/ActivityDefinition/send-message")
                .setStatus(PublicationStatus.ACTIVE)
                .setKind(ActivityDefinition.ActivityDefinitionKind.COMMUNICATIONREQUEST);
        activityDefinition.setId("send-message");
        var planDefinition = new PlanDefinition()
                .setUrl("http://test.fhir.org/fhir/PlanDefinition/two-messages")
                .setStatus(PublicationStatus.ACTIVE);
        planDefinition.setId("two-messages");
        for (var text : List.of("first", "second")) {
            var action = planDefinition.addAction().setTitle(text);
            action.setDefinition(new CanonicalType(activityDefinition.getUrl()));
            action.addDynamicValue()
                    .setPath("payload.contentString")
                    .setExpression(new Expression().setLanguage("text/fhirpath").setExpression("'%s'".formatted(text)));
        }
        var patient = new Patient();
        patient.setId("p1");
        var bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
        bundle.addEntry().setResource(patient);
        bundle.addEntry().setResource(activityDefinition);
        bundle.addEntry().setResource(planDefinition);
        var processor = new PlanDefinitionProcessor(new InMemoryFhirRepository(fhirContextR4, bundle));

        var carePlan = (CarePlan) processor.apply(
                Eithers.forRight3(planDefinition), "Patient/p1", null, null, null, null, null, null, null, null);

        var requestGroup = carePlan.getContained().stream()
                .filter(RequestGroup.class::isInstance)
                .map(RequestGroup.class::cast)
                .findFirst()
                .orElseThrow();
        assertEquals(
                List.of("#send-message", "#send-message2"),
                requestGroup.getAction().stream()
                        .map(a -> a.getResource().getReference())
                        .toList());
        var parser = fhirContextR4.newJsonParser();
        var served = parser.parseResource(CarePlan.class, parser.encodeResourceToString(carePlan));
        var payloads = served.getContained().stream()
                .filter(CommunicationRequest.class::isInstance)
                .map(r -> ((CommunicationRequest) r)
                        .getPayloadFirstRep()
                        .getContentStringType()
                        .getValue())
                .sorted()
                .toList();
        assertEquals(List.of("first", "second"), payloads);
    }
}
