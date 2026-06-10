package com.medvault.claims.service;

import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Validates CPT procedure codes and ICD-10 diagnosis codes, and enforces
 * CCI (Correct Coding Initiative) bundling rules.
 *
 * In production this would be backed by a database of code sets updated
 * quarterly, but here we use representative subsets to illustrate the logic.
 */
@Service
public class CodeValidationService {

    // ---- CPT code ranges (simplified representative set) ----

    /** Evaluation & Management codes. */
    private static final Set<String> VALID_CPT_CODES = new HashSet<>(Arrays.asList(
            // E/M Office visits
            "99202", "99203", "99204", "99205",
            "99211", "99212", "99213", "99214", "99215",
            // Hospital inpatient
            "99221", "99222", "99223", "99231", "99232", "99233",
            // Emergency department
            "99281", "99282", "99283", "99284", "99285",
            // Consultations
            "99241", "99242", "99243", "99244", "99245",
            // Preventive medicine
            "99381", "99382", "99383", "99384", "99385",
            "99391", "99392", "99393", "99394", "99395",
            // Surgery - integumentary
            "10021", "10060", "10061", "10120", "10121",
            "11000", "11042", "11043",
            // Surgery - musculoskeletal
            "20600", "20605", "20610",
            "27447", // total knee replacement
            "27130", // total hip replacement
            // Radiology
            "70553", "71046", "71048", "72148", "73721",
            // Pathology / Lab
            "80048", "80050", "80053", "80061",
            "85025", "85027", // CBC
            "87070", "87081", // cultures
            "36415", // venipuncture
            // Vaccination administration
            "90460", "90471", "90472",
            // Physical therapy
            "97110", "97112", "97140", "97530"
    ));

    /** ICD-10 diagnosis code prefixes we accept. Real system would validate the full code. */
    private static final Set<String> VALID_ICD10_PREFIXES = new HashSet<>(Arrays.asList(
            // Infectious diseases
            "A", "B",
            // Neoplasms
            "C", "D0", "D1", "D2", "D3", "D4",
            // Blood diseases
            "D5", "D6", "D7", "D8",
            // Endocrine
            "E",
            // Mental / behavioral
            "F",
            // Nervous system
            "G",
            // Eye / ear
            "H",
            // Circulatory
            "I",
            // Respiratory
            "J",
            // Digestive
            "K",
            // Skin
            "L",
            // Musculoskeletal
            "M",
            // Genitourinary
            "N",
            // Pregnancy
            "O",
            // Perinatal
            "P",
            // Congenital
            "Q",
            // Symptoms / signs
            "R",
            // Injury / poisoning
            "S", "T",
            // External causes
            "V", "W", "X", "Y",
            // Factors influencing health status
            "Z"
    ));

    /**
     * CCI bundling rules: maps a "column 1" (comprehensive) CPT code to a set
     * of "column 2" (component) codes that may NOT be billed separately unless
     * an appropriate modifier is present.
     */
    private static final Map<String, Set<String>> BUNDLING_RULES = new HashMap<>();

    static {
        // E/M bundling: higher level includes lower level
        BUNDLING_RULES.put("99215", Set.of("99211", "99212", "99213", "99214"));
        BUNDLING_RULES.put("99214", Set.of("99211", "99212", "99213"));
        BUNDLING_RULES.put("99205", Set.of("99202", "99203", "99204"));

        // Venipuncture bundled into CBC
        BUNDLING_RULES.put("85025", Set.of("36415"));

        // Comprehensive metabolic panel includes basic metabolic panel
        BUNDLING_RULES.put("80053", Set.of("80048"));

        // Joint injection bundled with E/M only if modifier 25 not present
        BUNDLING_RULES.put("20610", Set.of("99211", "99212", "99213"));
    }

    /** Modifiers that can unbundle a CCI column-2 code. */
    private static final Set<String> UNBUNDLING_MODIFIERS = Set.of(
            "25", // Significant, separately identifiable E/M service
            "59", // Distinct procedural service
            "XE", // Separate encounter
            "XS", // Separate structure
            "XP", // Separate practitioner
            "XU"  // Unusual non-overlapping service
    );

    // ---- Public API ----

    /**
     * Returns true if the CPT code is in our recognized code set.
     */
    public boolean isValidCptCode(String code) {
        if (code == null || code.isBlank()) {
            return false;
        }
        return VALID_CPT_CODES.contains(code.trim());
    }

    /**
     * Validates an ICD-10 diagnosis code.
     * Format: letter followed by 2-7 alphanumeric characters, optional dot after position 3.
     */
    public boolean isValidIcd10Code(String code) {
        if (code == null || code.isBlank()) {
            return false;
        }
        String normalized = code.trim().toUpperCase().replace(".", "");
        if (normalized.length() < 3 || normalized.length() > 7) {
            return false;
        }
        if (!Character.isLetter(normalized.charAt(0))) {
            return false;
        }
        // Check that the prefix maps to a valid ICD-10 chapter
        for (String prefix : VALID_ICD10_PREFIXES) {
            if (normalized.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks a set of CPT codes billed together for CCI bundling violations.
     *
     * @param procedureCodes list of (procedureCode, modifier) pairs
     * @return list of human-readable violation descriptions; empty if clean
     */
    public List<String> checkBundlingViolations(List<CodeModifierPair> procedureCodes) {
        List<String> violations = new ArrayList<>();
        Set<String> allCodes = new HashSet<>();
        Map<String, String> codeToModifier = new HashMap<>();

        for (CodeModifierPair pair : procedureCodes) {
            allCodes.add(pair.code());
            if (pair.modifier() != null && !pair.modifier().isBlank()) {
                codeToModifier.put(pair.code(), pair.modifier().trim());
            }
        }

        for (Map.Entry<String, Set<String>> rule : BUNDLING_RULES.entrySet()) {
            String comprehensive = rule.getKey();
            if (!allCodes.contains(comprehensive)) {
                continue;
            }
            for (String component : rule.getValue()) {
                if (allCodes.contains(component)) {
                    String modifier = codeToModifier.get(component);
                    if (modifier == null || !UNBUNDLING_MODIFIERS.contains(modifier)) {
                        violations.add(String.format(
                                "CCI bundling: %s is a component of %s and cannot be billed separately "
                                        + "without modifier 25, 59, or X{E/S/P/U}",
                                component, comprehensive));
                    }
                }
            }
        }
        return violations;
    }

    /**
     * Pair of CPT code and optional modifier.
     */
    public record CodeModifierPair(String code, String modifier) {
    }
}
