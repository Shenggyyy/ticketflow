def pytest_addoption(parser):
    parser.addoption(
        "--live-selection",
        action="store_true",
        help="Use the paid model and shared ledger for the six option-selection cases only.",
    )
