library CompositeComponentMultiGroup

using FHIR version '4.0.1'

parameter "Measurement Period" Interval<DateTime>

context Patient

// Multi-group component for composite cqm-groupId tests. Over the synthetic 4-patient group
// (birth years 1950, 1960, 1990, 2010) with a Measurement Period starting 2024-01-01:
//   group mg-1 numerator (age >= 60) selects the 1950 and 1960 patients (2/4)
//   group mg-2 numerator (age >= 30) selects the 1950, 1960 and 1990 patients (3/4)

define "Initial Population":
  exists (["Encounter"])

define "Denominator":
  "Initial Population"

define "Numerator Age 60":
  AgeInYearsAt(start of "Measurement Period") >= 60

define "Numerator Age 30":
  AgeInYearsAt(start of "Measurement Period") >= 30
