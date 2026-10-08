
from vex.parser.csaf_parser import CSAFParser
from vex.data.vulnerability import Vulnerability
from vex.data.remediation import Remediation
from vex.persistence.vex_persistence import VEXDatabaseManager

class TestCSAFParser:
    def test_parse(self):
        #document = ".\\tests\\test_files\\csaf\\cve-2022-35256.json"   # Windows
        document = "./tests/test_files/csaf/cve-2022-35256.json"    # Linux

        parser = CSAFParser()

        parser.parse(document)
        vulns = parser.get_vulnerabilities()

        assert len(vulns) == 1
        assert vulns[0].get_id() == "CVE-2022-35256"
        assert len(vulns) == 1
        assert "llhttp parser" in vulns[0].get_description()

    def test_rpm_product_reference_is_normalized_without_guessing(self):
        assert CSAFParser._split_product_reference(
            "openSUSE Tumbleweed:curl-8.17.0-1.1"
        ) == ("openSUSE Tumbleweed", "curl", (None, "8.17.0", "1.1", "rpm"))
        assert CSAFParser._split_product_reference(
            "openSUSE Tumbleweed:curl"
        ) == ("openSUSE Tumbleweed", "curl", None)
        assert CSAFParser._split_product_reference(
            "openSUSE Tumbleweed:package-with-ambiguous-version"
        )[2] is None

    def test_vendor_fix_is_used_only_when_unique_and_parseable(self):
        vuln = Vulnerability(validation="csaf")
        vuln.initialise()
        rem = Remediation()
        rem._set_category("vendor_fix")
        rem.add_fixed_package("openSUSE Tumbleweed", "curl-8.17.0-1.1")
        vuln.add_remediation(rem)
        assert CSAFParser._fix_version_for(vuln, "openSUSE Tumbleweed", "curl") == (
            None, "8.17.0", "1.1", "rpm"
        )
        rem.add_fixed_package("openSUSE Tumbleweed", "curl-8.18.0-1.1")
        assert CSAFParser._fix_version_for(vuln, "openSUSE Tumbleweed", "curl") is None

    def test_annotation_update_preserves_existing_fix_when_new_value_is_null(self):
        class Cursor:
            def __enter__(self): return self
            def __exit__(self, *args): pass
            def execute(self, query, params):
                self.query, self.params = query, params
            def fetchone(self): return ("AFFECTED",)
        class Connection:
            def cursor(self): self.value = Cursor(); return self.value
            def commit(self): pass
            def rollback(self): pass
        manager = VEXDatabaseManager.__new__(VEXDatabaseManager)
        manager.conn = Connection()
        assert manager.insert_vex_annotation(1, 2, 3, "AFFECTED") == "AFFECTED"
        assert "COALESCE(EXCLUDED.fix_version, suseVEXAnnotations.fix_version)" in manager.conn.value.query


if __name__ == "__main__":
    test = TestCSAFParser()
    test.test_parse()
