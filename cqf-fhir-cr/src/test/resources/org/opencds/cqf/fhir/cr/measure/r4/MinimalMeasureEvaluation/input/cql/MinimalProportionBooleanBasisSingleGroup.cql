library MinimalProportionBooleanBasisSingleGroup

using FHIR version '4.0.1'

parameter "Measurement Period" Interval<DateTime>

context Patient

define "Initial Population":
  exists (["Encounter"])

define "Denominator":
    "Initial Population"

define "Denominator Exclusion":
    AgeInYearsAt(date from start of "Measurement Period") between 75 and 90

define "Denominator Exception":
    AgeInYearsAt(date from start of "Measurement Period") <=3

define "Numerator Exclusion":
    AgeInYearsAt(date from start of "Measurement Period") > 90

define "Numerator":
    AgeInYearsAt(date from start of "Measurement Period") > 2


define "Measure Population Exclusions":
    "Denominator Exclusion"

define "Measure Population":
    "Denominator"

define "date of compliance":
    "Measurement Period"

define "always false":
    false

define "always true":
    true