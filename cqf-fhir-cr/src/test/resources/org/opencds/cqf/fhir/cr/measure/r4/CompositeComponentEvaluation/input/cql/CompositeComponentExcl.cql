library CompositeComponentExcl

using FHIR version '4.0.1'

parameter "Measurement Period" Interval<DateTime>

context Patient

// Boolean-basis proportion component WITH a denominator exclusion, for composite-measure tests.
// Over the synthetic 4-patient group (birth years 1950, 1960, 1990, 2010) with a Measurement Period
// starting 2024-01-01:
//   Denominator          = all 4 (has an Encounter)
//   Denominator Exclusion = age < 20 -> the 2010 patient (age 14)
//   Numerator            = age >= 30 -> 1950, 1960, 1990
// So the effective denominator is 3 and the numerator is 3.

define "Initial Population":
  exists (["Encounter"])

define "Denominator":
  "Initial Population"

define "Denominator Exclusion":
  AgeInYearsAt(start of "Measurement Period") < 20

define "Numerator":
  AgeInYearsAt(start of "Measurement Period") >= 30
