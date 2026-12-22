"""Domain exceptions (backend-design §4.5). Frozen interface."""


class CorruptFileError(Exception):
    """Image/PDF could not be decoded."""


class LLMError(Exception):
    def __init__(self, message: str, *, retryable: bool):
        super().__init__(message)
        self.retryable = retryable


class ExtractionFailedError(Exception):
    def __init__(self, message: str, attempts: int):
        super().__init__(message)
        self.attempts = attempts
