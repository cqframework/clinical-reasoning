package org.opencds.cqf.fhir.cr.measure;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.opencds.cqf.fhir.cql.EvaluationSettings;
import org.opencds.cqf.fhir.cr.measure.common.MembershipRules;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.utility.ValidationProfile;

public class MeasureEvaluationOptions {
    public static MeasureEvaluationOptions defaultOptions() {
        var options = new MeasureEvaluationOptions();
        options.setEvaluationSettings(EvaluationSettings.getDefault());
        return options;
    }

    private MembershipRules membershipRules = MembershipRules.STANDARD;
    private boolean isValidationEnabled = false;
    private Map<String, ValidationProfile> validationProfiles = new HashMap<>();
    private SubjectProviderOptions subjectProviderOptions;

    private boolean ensureSearchParameters = true;
    private EvaluationSettings evaluationSettings = null;
    private SupportingEvidenceMode supportingEvidenceMode = SupportingEvidenceMode.DECLARED;

    public boolean isValidationEnabled() {
        return this.isValidationEnabled;
    }

    public MeasureEvaluationOptions setValidationEnabled(boolean enableValidation) {
        this.isValidationEnabled = enableValidation;
        return this;
    }

    public Map<String, ValidationProfile> getValidationProfiles() {
        return validationProfiles;
    }

    public MeasureEvaluationOptions setValidationProfiles(Map<String, ValidationProfile> validationProfiles) {
        this.validationProfiles = validationProfiles;
        return this;
    }

    public MeasureEvaluationOptions setEvaluationSettings(EvaluationSettings evaluationSettings) {
        this.evaluationSettings = evaluationSettings;
        return this;
    }

    public EvaluationSettings getEvaluationSettings() {
        return this.evaluationSettings;
    }

    public SubjectProviderOptions getSubjectProviderOptions() {
        if (this.subjectProviderOptions == null) {
            subjectProviderOptions = new SubjectProviderOptions();
        }
        return subjectProviderOptions;
    }

    /** @param membershipRules decides which populations each item counts in, given what CQL returned */
    public MeasureEvaluationOptions setMembershipRules(MembershipRules membershipRules) {
        this.membershipRules = Objects.requireNonNull(membershipRules);
        return this;
    }

    public MembershipRules getMembershipRules() {
        return this.membershipRules;
    }

    /**
     * @deprecated use {@link #setMembershipRules} with {@link MembershipRules#STANDARD} for true or
     *     {@link MembershipRules#NONE} for false
     */
    @Deprecated(since = "4.19.0")
    public MeasureEvaluationOptions setApplyScoringSetMembership(boolean applyScoringSetMembership) {
        return setMembershipRules(applyScoringSetMembership ? MembershipRules.STANDARD : MembershipRules.NONE);
    }

    /** @deprecated use {@link #getMembershipRules} */
    @Deprecated(since = "4.19.0")
    public boolean getApplyScoringSetMembership() {
        return this.membershipRules != MembershipRules.NONE;
    }

    public MeasureEvaluationOptions setSupportingEvidenceMode(SupportingEvidenceMode supportingEvidenceMode) {
        this.supportingEvidenceMode = supportingEvidenceMode;
        return this;
    }

    public SupportingEvidenceMode getSupportingEvidenceMode() {
        return this.supportingEvidenceMode;
    }

    public boolean isEnsureSearchParameters() {
        return this.ensureSearchParameters;
    }

    public MeasureEvaluationOptions setEnsureSearchParameters(boolean ensureSearchParameters) {
        this.ensureSearchParameters = ensureSearchParameters;
        return this;
    }
}
