package dev.kretova.paymentplan.common.api

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.error.ExternalServiceException
import dev.kretova.paymentplan.common.error.UnauthorizedException
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.generated.model.ApiErrorResponse
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import java.time.ZoneOffset

@RestControllerAdvice
class ApiExceptionHandler(
	private val clock: Clock,
) {
	@ExceptionHandler(DomainValidationException::class)
	fun handleValidation(exception: DomainValidationException): ResponseEntity<ApiErrorResponse> =
		response(HttpStatus.BAD_REQUEST, exception.code, exception.message.orEmpty())

	@ExceptionHandler(DomainNotFoundException::class)
	fun handleNotFound(exception: DomainNotFoundException): ResponseEntity<ApiErrorResponse> =
		response(HttpStatus.NOT_FOUND, exception.code, exception.message.orEmpty())

	@ExceptionHandler(DomainConflictException::class)
	fun handleConflict(exception: DomainConflictException): ResponseEntity<ApiErrorResponse> =
		response(HttpStatus.CONFLICT, exception.code, exception.message.orEmpty())

	@ExceptionHandler(ExternalServiceException::class)
	fun handleExternalService(exception: ExternalServiceException): ResponseEntity<ApiErrorResponse> =
		response(HttpStatus.BAD_GATEWAY, exception.code, exception.message.orEmpty())

	@ExceptionHandler(UnauthorizedException::class)
	fun handleUnauthorized(exception: UnauthorizedException): ResponseEntity<ApiErrorResponse> =
		response(HttpStatus.UNAUTHORIZED, exception.code, exception.message.orEmpty())

	@ExceptionHandler(MissingRequestHeaderException::class)
	fun handleMissingHeader(exception: MissingRequestHeaderException): ResponseEntity<ApiErrorResponse> {
		if (exception.headerName.equals("X-Payment-Callback-Token", ignoreCase = true)) {
			return handleUnauthorized(UnauthorizedException.invalidPaymentCallbackToken())
		}
		return response(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Missing required header: ${exception.headerName}")
	}

	@ExceptionHandler(MethodArgumentNotValidException::class)
	fun handleBeanValidation(exception: MethodArgumentNotValidException): ResponseEntity<ApiErrorResponse> {
		val message = exception.bindingResult.fieldErrors.firstOrNull()?.let { error ->
			"${error.field}: ${error.defaultMessage}"
		} ?: "Request validation failed"

		return response(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message)
	}

	@ExceptionHandler(HttpMessageNotReadableException::class)
	fun handleUnreadableRequest(exception: HttpMessageNotReadableException): ResponseEntity<ApiErrorResponse> =
		response(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Request body is missing or malformed")

	@ExceptionHandler(MethodArgumentTypeMismatchException::class)
	fun handleInvalidPathParameter(exception: MethodArgumentTypeMismatchException): ResponseEntity<ApiErrorResponse> =
		response(HttpStatus.BAD_REQUEST, "INVALID_PATH_PARAMETER", "${exception.name} has an invalid value")

	private fun response(status: HttpStatus, code: String, message: String): ResponseEntity<ApiErrorResponse> =
		ResponseEntity.status(status).body(ApiErrorResponse(code, message, clock.now().atOffset(ZoneOffset.UTC)))
}
