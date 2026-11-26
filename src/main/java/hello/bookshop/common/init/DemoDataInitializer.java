package hello.bookshop.common.init;

import hello.bookshop.product.domain.Product;
import hello.bookshop.product.domain.ProductImage;
import hello.bookshop.product.mapper.ProductMapper;
import hello.bookshop.product.type.ProductImageType;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@Profile("demo")
@RequiredArgsConstructor
public class DemoDataInitializer implements CommandLineRunner {

    private static final String UPLOAD_DIR = "/Users/ji/bookshop-upload/";
    private static final String IMAGE_PATH_PREFIX = "/upload/";
    private static final Long DEMO_ADMIN_MEMBER_ID = 10L;

    private final ProductMapper productMapper;

    @Override
    public void run(String... args) throws Exception {
        createUploadDirectory();

        Map<Long, List<DemoBook>> booksByCategory = createDemoBooks();

        for (Map.Entry<Long, List<DemoBook>> entry : booksByCategory.entrySet()) {
            Long categoryId = entry.getKey();

            for (DemoBook book : entry.getValue()) {
                Product product = Product.create(
                        categoryId,
                        book.name(),
                        book.author(),
                        book.publisher(),
                        book.price(),
                        book.stockQuantity(),
                        book.description(),
                        DEMO_ADMIN_MEMBER_ID
                );

                productMapper.saveProduct(product);

                String slug = createSlug(book.name()) + "-" + product.getProductId();

                String thumbnailFileName = slug + "-thumbnail.png";
                String detailFileName = slug + "-detail.png";

                createThumbnailImage(book, thumbnailFileName);
                createDetailImage(book, detailFileName);

                saveProductImage(product.getProductId(), book.name(), thumbnailFileName, ProductImageType.THUMBNAIL, 1);
                saveProductImage(product.getProductId(), book.name(), detailFileName, ProductImageType.DETAIL, 1);
            }
        }
    }

    private void saveProductImage(
            Long productId,
            String productName,
            String storedFileName,
            ProductImageType imageType,
            int sortOrder
    ) {
        ProductImage image = ProductImage.create(
                productId,
                productName + ".png",
                storedFileName,
                IMAGE_PATH_PREFIX + storedFileName,
                imageType,
                sortOrder
        );

        productMapper.saveProductImage(image);
    }

    private void createUploadDirectory() {
        File directory = new File(UPLOAD_DIR);

        if (!directory.exists()) {
            directory.mkdirs();
        }
    }

    private void createThumbnailImage(DemoBook book, String fileName) throws Exception {
        int width = 360;
        int height = 520;

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setColor(new Color(243, 244, 246));
        g.fillRect(0, 0, width, height);

        g.setColor(Color.WHITE);
        g.fillRoundRect(34, 38, width - 68, height - 76, 26, 26);

        g.setColor(new Color(31, 41, 55));
        g.setStroke(new BasicStroke(3));
        g.drawRoundRect(34, 38, width - 68, height - 76, 26, 26);

        g.setColor(new Color(107, 114, 128));
        g.setFont(new Font("Apple SD Gothic Neo", Font.BOLD, 18));
        drawCenteredString(g, "BookShop", width, 104);

        g.setColor(new Color(17, 24, 39));
        g.setFont(new Font("Apple SD Gothic Neo", Font.BOLD, 34));
        drawWrappedCenteredString(g, book.name(), width, 236, 42, 230);

        g.setColor(new Color(156, 163, 175));
        g.setStroke(new BasicStroke(1));
        g.drawLine(90, 346, width - 90, 346);

        g.setColor(new Color(75, 85, 99));
        g.setFont(new Font("Apple SD Gothic Neo", Font.PLAIN, 17));
        drawCenteredString(g, book.author(), width, 392);

        g.dispose();

        ImageIO.write(image, "png", new File(UPLOAD_DIR + fileName));
    }

    private void createDetailImage(DemoBook book, String fileName) throws Exception {
        int width = 900;
        int height = 600;

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setColor(new Color(245, 245, 245));
        g.fillRect(0, 0, width, height);

        g.setColor(Color.WHITE);
        g.fillRoundRect(70, 70, width - 140, height - 140, 34, 34);

        g.setColor(new Color(31, 41, 55));
        g.setStroke(new BasicStroke(3));
        g.drawRoundRect(70, 70, width - 140, height - 140, 34, 34);

        g.setColor(new Color(107, 114, 128));
        g.setFont(new Font("Apple SD Gothic Neo", Font.BOLD, 22));
        drawCenteredString(g, "BookShop Detail", width, 160);

        g.setColor(new Color(17, 24, 39));
        g.setFont(new Font("Apple SD Gothic Neo", Font.BOLD, 44));
        drawWrappedCenteredString(g, book.name(), width, 300, 54, 650);

        g.setColor(new Color(75, 85, 99));
        g.setFont(new Font("Apple SD Gothic Neo", Font.PLAIN, 18));
        drawCenteredString(g, book.publisher(), width, 450);

        g.dispose();

        ImageIO.write(image, "png", new File(UPLOAD_DIR + fileName));
    }

    private Map<Long, List<DemoBook>> createDemoBooks() {
        Map<Long, List<DemoBook>> booksByCategory = new LinkedHashMap<>();

        booksByCategory.put(1L, List.of(
                book("세이노의 가르침", "세이노", "데이원", 7200, 50, "삶과 돈, 태도에 대한 현실적인 조언을 담은 베스트셀러입니다."),
                book("불편한 편의점", "김호연", "나무옆의자", 14000, 42, "편의점을 배경으로 사람들의 사연을 따뜻하게 그린 소설입니다."),
                book("돈의 심리학", "모건 하우절", "인플루엔셜", 17800, 35, "돈을 대하는 인간의 심리와 장기적 사고를 다룬 경제 교양서입니다."),
                book("역행자", "자청", "웅진지식하우스", 17500, 30, "자기계발과 경제적 자유에 대한 실천 방법을 정리한 도서입니다."),
                book("트렌드 코리아 2026", "김난도", "미래의창", 19000, 40, "소비 트렌드와 사회 변화를 전망하는 트렌드 분석서입니다."),
                book("원씽", "게리 켈러", "비즈니스북스", 15000, 32, "가장 중요한 한 가지에 집중하는 방법을 알려주는 자기계발서입니다."),
                book("아주 작은 습관의 힘", "제임스 클리어", "비즈니스북스", 16800, 44, "작은 습관이 장기적으로 큰 변화를 만드는 원리를 설명합니다."),
                book("생각에 관한 생각", "대니얼 카너먼", "김영사", 22000, 24, "인간의 판단과 의사결정 방식을 다룬 심리학 고전입니다."),
                book("몰입", "황농문", "알에이치코리아", 16000, 28, "깊은 집중을 통해 성과를 만드는 방법을 설명합니다."),
                book("그릿", "앤절라 더크워스", "비즈니스북스", 18000, 34, "성취를 만드는 끈기와 열정의 힘을 다룬 도서입니다."),
                book("데일 카네기 인간관계론", "데일 카네기", "현대지성", 11500, 45, "관계를 부드럽게 만드는 커뮤니케이션 원칙을 다룹니다."),
                book("기분이 태도가 되지 않게", "레몬심리", "갤리온", 14800, 26, "감정을 다스리고 태도를 정리하는 방법을 소개합니다.")
        ));

        booksByCategory.put(2L, List.of(
                book("AI 시대의 일하는 법", "박지훈", "북랩", 18000, 30, "AI 도구를 활용해 업무 생산성을 높이는 방법을 소개합니다."),
                book("백엔드 개발자 취업 가이드", "공지훈", "BookShop", 22000, 25, "백엔드 취업 준비에 필요한 프로젝트와 면접 전략을 정리했습니다."),
                book("Spring Boot 실전 프로젝트", "김스프링", "테크북스", 32000, 20, "Spring Boot 기반 웹 애플리케이션 구현 흐름을 다룹니다."),
                book("처음 배우는 클라우드", "이현우", "한빛미디어", 25000, 34, "클라우드 서비스의 기본 개념과 운영 흐름을 설명합니다."),
                book("모던 자바스크립트 입문", "윤인성", "길벗", 28000, 31, "JavaScript 문법과 브라우저 기반 개발 흐름을 정리합니다."),
                book("실전 MySQL 튜닝", "강민철", "위키북스", 30000, 18, "MySQL 쿼리 최적화와 인덱스 설계를 실전 중심으로 설명합니다."),
                book("개발자를 위한 HTTP", "정태현", "인사이트", 26000, 36, "HTTP 프로토콜과 웹 통신 구조를 개발자 관점에서 다룹니다."),
                book("서비스 설계 첫걸음", "최유진", "에이콘", 24000, 22, "서비스 구조와 도메인 설계의 기본기를 설명합니다."),
                book("테스트 코드 입문", "박테스트", "테크북스", 23000, 28, "단위 테스트와 통합 테스트 작성 방법을 소개합니다."),
                book("Redis 활용 노트", "김레디스", "한빛미디어", 27000, 24, "Redis 자료구조와 캐싱 전략을 예제로 설명합니다."),
                book("Docker 시작하기", "이도커", "길벗", 26000, 33, "컨테이너 기반 개발 환경 구성 방법을 소개합니다."),
                book("프론트엔드 UI 패턴", "한지민", "위키북스", 29000, 21, "사용자 화면을 구성하는 주요 UI 패턴을 설명합니다.")
        ));

        booksByCategory.put(3L, List.of(
                book("달러구트 꿈 백화점", "이미예", "팩토리나인", 13800, 30, "꿈을 사고파는 백화점을 배경으로 펼쳐지는 따뜻한 판타지 소설입니다."),
                book("아몬드", "손원평", "창비", 12000, 25, "감정을 느끼기 어려운 소년의 성장을 그린 장편소설입니다."),
                book("불변의 밤", "한소리", "문학동네", 15000, 18, "잊히지 않는 기억과 관계를 섬세하게 그린 현대소설입니다."),
                book("메리골드 마음 세탁소", "윤정은", "북로망스", 15000, 35, "마음의 얼룩을 씻어내는 공간을 그린 힐링 소설입니다."),
                book("어서 오세요 휴남동 서점입니다", "황보름", "클레이하우스", 15000, 27, "동네 서점을 중심으로 사람들의 회복을 그린 소설입니다."),
                book("파친코", "이민진", "문학사상", 15800, 22, "가족의 삶과 시대의 변화를 깊게 담아낸 장편소설입니다."),
                book("구의 증명", "최진영", "은행나무", 12000, 33, "상실과 기억을 독특한 문체로 풀어낸 소설입니다."),
                book("소년이 온다", "한강", "창비", 15000, 26, "역사의 상처와 인간의 존엄을 다룬 장편소설입니다."),
                book("작별하지 않는다", "한강", "문학동네", 16800, 19, "기억과 애도를 깊게 다루는 문학 작품입니다."),
                book("모순", "양귀자", "쓰다", 13000, 31, "삶의 모순과 가족의 의미를 다룬 장편소설입니다."),
                book("나미야 잡화점의 기적", "히가시노 게이고", "현대문학", 14800, 29, "고민 상담 편지를 통해 이어지는 따뜻한 이야기입니다."),
                book("오늘 밤 세계에서 이 사랑이 사라진다 해도", "이치조 미사키", "모모", 14000, 24, "기억과 사랑을 소재로 한 감성 소설입니다.")
        ));

        booksByCategory.put(4L, List.of(
                book("자바의 정석", "남궁성", "도우출판", 30000, 50, "Java 기초 문법부터 객체지향 개념까지 체계적으로 학습할 수 있는 입문서입니다."),
                book("토비의 스프링", "이일민", "에이콘", 42000, 30, "Spring 프레임워크의 핵심 원리와 설계 철학을 깊이 있게 다룹니다."),
                book("클린 코드", "로버트 C. 마틴", "인사이트", 33000, 35, "읽기 좋은 코드와 유지보수 가능한 설계 원칙을 다룹니다."),
                book("이펙티브 자바", "조슈아 블로크", "인사이트", 36000, 28, "Java 개발자가 알아야 할 API 설계와 객체 활용법을 다룹니다."),
                book("객체지향의 사실과 오해", "조영호", "위키북스", 20000, 26, "객체지향 설계의 핵심 개념을 이야기 형식으로 설명합니다."),
                book("오브젝트", "조영호", "위키북스", 38000, 20, "객체지향 설계와 책임 중심 설계를 깊이 있게 다룹니다."),
                book("리팩터링", "마틴 파울러", "한빛미디어", 35000, 23, "기존 코드를 안전하게 개선하는 리팩터링 기법을 설명합니다."),
                book("테스트 주도 개발", "켄트 벡", "인사이트", 25000, 21, "테스트를 중심으로 소프트웨어를 개발하는 방식을 설명합니다."),
                book("도메인 주도 설계 첫걸음", "블라드 코노노프", "한빛미디어", 28000, 24, "DDD의 기본 개념과 실무 적용 방향을 소개합니다."),
                book("HTTP 완벽 가이드", "데이비드 고울리", "인사이트", 39000, 18, "HTTP의 구조와 웹 동작 원리를 자세히 다룹니다."),
                book("SQL 첫걸음", "아사이 아츠시", "한빛미디어", 22000, 37, "SQL 기초와 데이터 조회 방법을 쉽게 설명합니다."),
                book("그림으로 배우는 네트워크", "Gene", "영진닷컴", 18000, 32, "네트워크 기본 개념을 그림과 함께 설명합니다.")
        ));

        booksByCategory.put(5L, List.of(
                book("아침의 루틴", "김하루", "북스톤", 15000, 30, "하루를 정돈하는 아침 습관과 실천법을 소개합니다."),
                book("몰입의 기술", "박성장", "더퀘스트", 17000, 25, "깊은 집중을 만드는 환경과 사고 방식을 다룹니다."),
                book("기록의 쓸모", "이승희", "북스톤", 15000, 31, "일상의 기록이 생각과 성장을 돕는 과정을 소개합니다."),
                book("말 그릇", "김윤나", "카시오페아", 16000, 28, "말과 태도를 돌아보는 커뮤니케이션 도서입니다."),
                book("일의 격", "신수정", "턴어라운드", 18000, 24, "일하는 태도와 성장의 방향을 정리한 도서입니다."),
                book("내가 가진 것을 세상이 원하게 하라", "최인아", "해냄", 18000, 23, "자신의 강점을 발견하고 일로 연결하는 방법을 다룹니다."),
                book("나는 왜 생각이 많을까", "홋타 슈고", "서사원", 15000, 33, "과도한 생각을 정리하는 심리 습관을 설명합니다."),
                book("멘탈의 연금술", "보도 섀퍼", "토네이도", 17000, 27, "어려운 상황에서도 버티는 마음의 힘을 다룹니다."),
                book("더 마인드", "하와이 대저택", "웅진지식하우스", 19000, 26, "목표를 향한 사고방식과 실천 방법을 설명합니다."),
                book("일 잘하는 사람은 단순하게 합니다", "박소연", "더퀘스트", 16000, 35, "업무를 단순하게 정리하고 전달하는 방법을 소개합니다."),
                book("인생의 태도", "웨인 다이어", "더퀘스트", 17000, 22, "삶을 대하는 관점과 태도를 정리한 자기계발서입니다."),
                book("생각 정리 스킬", "복주환", "천그루숲", 16000, 34, "복잡한 생각을 구조화하고 표현하는 방법을 설명합니다.")
        ));

        return booksByCategory;
    }

    private String createSlug(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("[^a-zA-Z0-9가-힣]", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");

        return normalized.toLowerCase();
    }

    private Color colorByTitle(String title) {
        int hash = Math.abs(title.hashCode());

        Color[] colors = {
                new Color(37, 99, 235),
                new Color(22, 163, 74),
                new Color(147, 51, 234),
                new Color(234, 88, 12),
                new Color(220, 38, 38),
                new Color(8, 145, 178)
        };

        return colors[hash % colors.length];
    }

    private void drawCenteredString(Graphics2D g, String text, int width, int y) {
        FontMetrics metrics = g.getFontMetrics();
        int x = (width - metrics.stringWidth(text)) / 2;
        g.drawString(text, x, y);
    }

    private void drawWrappedCenteredString(Graphics2D g, String text, int width, int startY, int lineHeight, int maxWidth) {
        FontMetrics metrics = g.getFontMetrics();

        if (metrics.stringWidth(text) <= maxWidth) {
            drawCenteredString(g, text, width, startY);
            return;
        }

        String[] words = text.contains(" ") ? text.split(" ") : text.split("");
        StringBuilder line = new StringBuilder();
        int y = startY;

        for (String word : words) {
            String delimiter = text.contains(" ") ? " " : "";
            String next = line.isEmpty() ? word : line + delimiter + word;

            if (metrics.stringWidth(next) > maxWidth) {
                drawCenteredString(g, line.toString(), width, y);
                line = new StringBuilder(word);
                y += lineHeight;
            } else {
                line = new StringBuilder(next);
            }
        }

        if (!line.isEmpty()) {
            drawCenteredString(g, line.toString(), width, y);
        }
    }

    private static DemoBook book(
            String name,
            String author,
            String publisher,
            int price,
            int stockQuantity,
            String description
    ) {
        return new DemoBook(
                name,
                author,
                publisher,
                price,
                stockQuantity,
                description
        );
    }

    private record DemoBook(
            String name,
            String author,
            String publisher,
            int price,
            int stockQuantity,
            String description
    ) {
    }
}
