"""Import guard for CPE-only fixtures in lab images lacking packageurl-python.

The production parser is used. A PURL fixture fails immediately rather than
being interpreted by this guard; no PURL processing is exercised in this run.
"""


class PackageURL:
    @classmethod
    def from_string(cls, value):
        raise RuntimeError("PURL parsing is outside this CPE-only validation")
