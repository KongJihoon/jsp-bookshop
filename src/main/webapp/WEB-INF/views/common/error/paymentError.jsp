<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>

<c:set var="contextPath" value="${pageContext.request.contextPath}"/>

<!DOCTYPE html>
<html lang="ko">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">

    <title>결제 결과 확인 | BookShop</title>

    <link href="https://cdn.jsdelivr.net/npm/bootstrap@5.3.3/dist/css/bootstrap.min.css"
          rel="stylesheet">
    <link href="${contextPath}/css/bookshop.css" rel="stylesheet">
</head>

<body class="bg-light">

<div class="container py-5">
    <div class="row justify-content-center">
        <div class="col-md-7 col-lg-6">
            <div class="card border-0 shadow-sm rounded-4">
                <div class="card-body text-center p-5">

                    <h1 class="h3 fw-bold mb-3">
                        결제 결과 확인이 필요합니다
                    </h1>

                    <c:if test="${not empty errorMessage}">
                        <p class="text-muted mb-3">
                            <c:out value="${errorMessage}"/>
                        </p>
                    </c:if>

                    <p class="text-muted mb-4">
                        추가 결제를 진행하기 전에 결제 완료 여부를 확인해주세요.
                    </p>

                    <a href="${contextPath}/" class="btn btn-primary">
                        홈으로
                    </a>

                </div>
            </div>
        </div>
    </div>
</div>

</body>
</html>