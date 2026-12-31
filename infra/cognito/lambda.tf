data "archive_file" "claims" {
  type        = "zip"
  source_file = "${path.module}/lambda/claims.py"
  output_path = "${path.module}/lambda/claims.zip"
}

resource "aws_cloudwatch_log_group" "claims" {
  name              = "/aws/lambda/${var.prefixo}-cognito-claims"
  retention_in_days = var.retencao_logs_dias
}

resource "aws_iam_role" "lambda_claims" {
  name = "${var.prefixo}-cognito-claims"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "lambda.amazonaws.com" }
      Condition = { StringEquals = { "aws:SourceAccount" = data.aws_caller_identity.atual.account_id } }
    }]
  })
}

resource "aws_iam_role_policy" "lambda_claims_logs" {
  name = "logs"
  role = aws_iam_role.lambda_claims.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect   = "Allow"
      Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
      Resource = "${aws_cloudwatch_log_group.claims.arn}:*"
    }]
  })
}

resource "aws_lambda_function" "claims" {
  function_name    = "${var.prefixo}-cognito-claims"
  role             = aws_iam_role.lambda_claims.arn
  runtime          = "python3.13"
  architectures    = ["arm64"]
  handler          = "claims.handler"
  timeout          = 5
  memory_size      = 128
  filename         = data.archive_file.claims.output_path
  source_code_hash = data.archive_file.claims.output_base64sha256

  depends_on = [
    aws_cloudwatch_log_group.claims,
    aws_iam_role_policy.lambda_claims_logs,
  ]
}

resource "aws_lambda_permission" "cognito_claims" {
  statement_id  = "AllowCognitoInvoke"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.claims.function_name
  principal     = "cognito-idp.amazonaws.com"
  source_arn    = aws_cognito_user_pool.principal.arn
}
