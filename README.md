# TripMate

친구 3~15명이 같이 가는 국내 여행을 **가기 전 정하기부터 다녀와서 나누기까지** 한 방에서 하는 웹 서비스다.
설치 없이 카톡 링크로 들어오고, 친구는 이름만 쓰고 바로 참여할 수 있다.
부트캠프 2기 팀 프로젝트(박재현·문지훈·김현수).

| 기능 | 하는 일 |
|---|---|
| 초대·참여 | 카톡 링크 하나. 친구는 이름만 쓰고 바로(손님), 카카오로 로그인하면 다른 기기에서도 나로(권하는 띠는 설문을 끝낸 뒤에만 뜬다). 다음 날 같은 휴대폰은 저절로 로그인. 없는 초대 코드면 이름 칸 없이 처음부터 "링크가 맞지 않아요"와 첫 화면 단추 |
| 날짜 맞추기 | 각자 되는 날을 누르면(먼 달은 달 이름을 한 번, 주말은 "이 달 금·토·일 다 돼요" 한 번) 겹친 날과 2박·1박·당일 후보 셋. 방장이 한 번에 정한다. 안 누른 사람은 누구나 "콕 찌르기" |
| 설문 → 역할 추천 | 1분 설문으로 운전·총무·장보기를 정하고, 카드마다 근거("차가 있어서")를 보여 준다. 두 명만 답해도 바로 나누고, 한 명 답할 때마다 저절로 다시 맞춘다. 손으로 옮긴 카드는 그대로 둔다. 사람이 자리보다 많으면 자리를 더해 모두 하나씩 맡는다 |
| 나의 여행 유형 | 설문 끝에 MBTI 처럼 유형 하나("즉흥 모험가"). 기본은 설문 규칙 9가지, AI 키가 있으면 답과 "꼭 하고 싶은 것" 한 줄을 읽고 그 사람만의 이름을 짓는다. 지은 이름은 저장해 두고 설문을 다시 하거나 "다시 짓기"를 누를 때만 새로 짓는다. "단톡에 자랑하기" 글 끝에 설문 링크가 붙는다 |
| 숙소 빈 칸 채우기(AI) | 숙소 링크에서 1박 값이나 조건을 못 찾으면 AI 가 페이지 공개 소개 글을 읽고 빈 칸만 채운다. 글에 없는 값은 버리고, 화면에 "AI가 채웠어요"라고 밝힌다. 올리기 전에 사람이 보고 고친다 |
| 영수증 사진(AI) | 정산의 "먼저 낸 돈 적기"에서 사진을 고르면 금액·종류·가게 이름이 칸에 채워진다. 적기는 사람이 숫자를 보고 누른다. 물어보기 창의 카메라 단추로는 다섯 장까지 한 번에 올리고(PC 는 붙여 넣기도), "이건 재현이랑 둘이"처럼 말을 같이 쓰면 나눌 사람까지 채운다. 사진은 저장하지 않고, AI 키가 있을 때만 단추가 보인다 |
| 물어보기(AI) | 방 화면 어디서나 "물어보기". "나 지금 뭐 하면 돼?", "아직 설문 안 한 사람", "우리한테 맞는 숙소", "나 얼마 보내", "단톡 공지 써 줘"에 이 방 정보만 읽고 답한다. "고기 9만 6천 원 내가 냈어", "하루 늦게 가", "운전은 내가 할게"처럼 말하면 칸을 다 채운 단추를 답 아래에 띄우고, 저장은 사람이 눌러야 된다. 할 일을 물으면 글로 시키지 않고 할 일마다 단추를 띄운다. 숙소 표·탈 차처럼 골라야 하는 일은 후보마다 하나씩, 설문처럼 채팅에서 못 끝내는 일은 그 화면을 여는 단추다. 하나를 누르면 "다음 할 일 보기"로 이어진다. 방장은 개요의 "AI로 방 설정하기"에서 "25일부터 27일, 아침 9시 합정역, 회비 10만 원"처럼 말하면 설정마다 단추가 나오고 "모두 저장" 한 번으로 끝난다(쓴 돈·모이는 곳·회비·살 것·되는 날·설문·투표·숙소 찾기와 후보 올리기·메모·들를 마트·콕 찌르기·역할·여행 날짜·오가는 날·술·탈 차·냈어요·보냈어요·돈 규칙·숙소 정하기·이름만 넣기·방 이름·방 뽑기·당번 뽑기, 장보기 줄·역할 빼기, 잘못 적은 것 지우기까지). 주절주절 길게 말해도 할 일을 골라 단추를 12개까지 한 번에 만들고, 아닌 것은 ×로 뺀다. "숙소 못 고르겠어"에는 방 정보로 하나를 골라 까닭과 함께 권한다. 사람 빼기·방장 넘기기·방 지우기는 되돌리기 어려워 화면에서만 한다. 고쳐 말하면 아직 안 누른 앞 단추는 새 단추로 바뀐다. 장보기·정산·개요에도 "AI로 적기" 단추가 있다. 질문 고르기와 안내는 새 대화에서만 보이고, 대화가 시작되면 그 자리까지 대화 칸이 쓴다. 탭을 옮겨도 대화와 "모두 저장"이 이어지고(이 브라우저 탭에만), 한 시간에 몇 번 남았는지 5번 아래부터 보인다. 단추는 아래로 읽는 동안 말풍선 그림만 남은 동그라미로 접혀 글을 덜 가리고, 위로 올리면 "물어보기" 글이 다시 펴진다. 휴대폰은 아래에서 올라오는 시트로 열리고 손잡이를 잡아 90px 넘게 내리면 닫힌다(덜 내리면 제자리로). "이거 어떻게 쓰는 거야?", "글씨가 작아", "친구 어떻게 불러?"처럼 쓰는 법을 물어도 그 메뉴를 바로 누르는 단추를 띄운다 |
| 실시간 역할 보드 | 카드를 옮기면 같은 방 사람들 화면에도 바로 바뀐다. 둘이 동시에 옮기면 늦은 쪽은 409. 결과는 여행지 사진·역할 사진이 든 그림 카드로 단톡방에 |
| 방 규칙 | 운전자 기름값, 전날 불참 예약금, 술값. 정산 계산에 그대로 들어간다. 처음 방장은 "많이들 하는 대로 한 번에 정하기"로 셋을 같이 넣고 다른 것만 바꾼다 |
| 회비 | 1인 얼마를 총무에게 미리 걷고 "냈어요" 한 번. 다녀오면 남은 회비를 돌려주거나 모자란 만큼 더 걷는 줄이 정산에 저절로 나온다. 회비를 걷은 방은 정산도 총무하고만 주고받는다(친구끼리 여러 줄로 엇갈리지 않게) |
| 말로 숙소 찾기(AI·지도) | "바베큐 되는 조용한 독채"처럼 적으면 AI 가 검색어로 바꿔 카카오 지도에서 여섯 곳까지 찾고, 지도와 차로 걸리는 시간을 같이 보인다. "후보로 올리기"를 누르면 투표 후보가 된다. 가격과 빈방은 지도에 없어서 이름을 눌러 확인한다 |
| 숙소 추천받기(지도) | 찾기 칸을 비워 두고 "우리에게 맞는 곳 추천받기"를 누르면 설문 "어떤 숙소가 끌려요?"에서 많이 고른 종류(독채·풀빌라·글램핑·호텔·리조트)부터 돌아가며 세 곳을 고른다. 고른 사람이 없으면 펜션으로 찾는다. "다른 곳 보기"는 이미 본 곳과 후보에 올린 곳을 빼고 다음 세 곳을 준다. 결과 위 종류 칩을 누르면 그 종류만 본다. 종류마다 검색어가 정해져 있어 AI 를 부르지 않는다. 빈방·값·예약 가능 여부는 카카오맵이 주지 않아 숙소 페이지에서 확인한다 |
| 여행 코스 | 방장이 개요 "필요할 때만"에서 코스 추천을 누르면 정한 숙소(없으면 방 지역) 둘레 카카오맵에서 날마다 구경·점심·카페·마트를 고른다. 설문의 노는 취향을 보고, 마음에 안 드는 곳만 다른 곳으로 바꾼 뒤 정하면 모두의 개요에 번호 지도로 보인다. AI 는 쓰지 않고 닷새까지만 짠다 |
| 장소가 나오면 지도도 | 숙소 후보는 하나만 있어도 지도에 찍고, 여럿이면 한 지도에 모은다. 이름표에는 1인 값이 적혀 있고, 누르면 그 숙소 카드로 간다. 카드에는 우리 차로 평균 몇 시간인지가 나오고 "제일 가까워요"·"제일 싸요"가 하나씩 붙는다. 정한 숙소에는 카카오맵 "길찾기"를 둔다. 숙소를 정하면 근처 마트·식당·카페·편의점·주유소가 지도와 목록으로 나오고, 장보기 화면에도 근처 마트 지도가 있다. 어느 지도든 누르면 크게 볼 수 있다. 차가 없는 방은 모이는 곳을 지도로 본다 |
| 숙소 투표 | 링크나 지도 앱 공유 글을 통째로 붙이면 제목·사진·최저가·편의시설을 채우고 1인 얼마를 보인다. 기준 인원과 1명 추가 요금을 적으면 우리 인원의 추가 요금까지 더해 1박·전체 박 수·1인 값을 셈한다. 설문에서 "없으면 아쉬워요"로 고른 사람 수를 막대와 **방사형 차트**(PC)로 보여 "의견 갈림"을 드러내고, 올린 사람과 방장은 조건을 고치거나 지운다(지우기는 편집 아이콘을 눌렀을 때만 보인다. 올린 사람이 나가도 방장이 정리). 카드에는 "5표 · 재현, 도윤"처럼 누가 골랐는지 적고 단추는 "투표하기"와 "내 표 ✓" 둘이다. 방장이 최종 숙소를 정하면 투표가 마감되고, 취향 표와 찾기 칸은 다시 투표할 때까지 숨긴다 |
| 교통비 | 카카오 길찾기로 기름값·톨비, 규칙대로 운전자를 빼고 나눈다 |
| 장보기 | 인원·술 마시는 사람·박 수로 양을 계산, "내가 살게". 방을 막 만들어 혼자이거나 날짜가 없으면 양이 저절로 바뀐다고 한 줄 적어 둔다. 안 맡은 것은 "남은 것 다 내가 살게" 한 번에. 쓴 돈은 마트 영수증 합계 한 번만 적거나, 원하면 줄마다 적는다. 공용 준비물은 "내가 챙길게". 친구들이 맡은 것이 셋 이상이면 맨 아래에 접어 남은 것만 위에 보인다. 목록에 없는 것(마시멜로, 튜브)은 누구나 직접 더한다(살 것·챙겨 갈 것, 방마다 30줄). 필요 없는 줄은 ×로 빼고(PC 는 줄에 마우스를 올리면 나온다), 뺀 것은 목록 아래 "뺀 것 n개"에서 다시 넣는다. "집에서 가져올 것"에서 쌈장이나 집게를 누르면 챙겨 갈 것에 내 이름으로 붙고, 같은 것은 살 것에서 빠진다. 떠나기 전에는 가는 길에 있는 마트를 덜 돌아가는 순서로 보이고 바로 "들르기"를 누른다. 마트에서는 내가 맡은 것을 담을 때마다 동그라미를 눌러 흐리게 한다(그 휴대폰에만 남는다) |
| 모이는 곳·방 뽑기 | 시간은 자주 모이는 여덟(오전 7시~오후 8시)이나 30분씩, 차마다 태우는 시간도 같다. 모일 시간·장소는 하루 전부터 방 머리에. 방·침대는 서버가 섞어 공평하게 |
| 당번 뽑기 | 여행 중 개요에서 설거지·고기 굽기·커피 사기·심부름을 누르면 서버가 한 명을 뽑아 모두의 화면에 띄운다. 바로 앞에 걸린 사람과 그날 없는 사람은 뺀다 |
| 잘못 눌러도 | 차를 바꾸거나 "남은 것 다 내가 살게"를 누르면 알림에 "되돌리기"가 6초 뜬다. 여행이 시작되면 낸 돈 적는 칸은 식비가 먼저 골라져 있고, 적으면 "식비 12,000원 적었어요"로 무엇이 들어갔는지 보인다. 숙소 찾기는 빈칸으로 눌러도 펜션을 찾아 준다. 인터넷이 끊겨도 친 금액은 남는다 |
| 차 나누기 | 카카오 지도에 모이는 곳·차마다 태우는 곳·정한 숙소를 찍고 숙소까지 실제로 달리는 도로를 따라 길을 그린다. 숙소를 정하기 전에는 방 지역까지이고, 정하면 도착지·교통비가 그 숙소로 바뀐다. 가는 길에 들를 마트를 고르면 장보기 맡은 사람이 탄 차만 마트를 거쳐 간다(도착해서 걸어갈 마트는 안 골라도 된다). 지도 아래에 차마다 걸리는 시간·거리·많이 달리는 도로와 카카오맵 "길찾기" 단추가 있다. 지도나 "크게 보기"를 누르면 화면 가득 커져서 끌고 키울 수 있고, 닫기·뒤로 가기·Esc 로 돌아온다. 이름표를 누르면 카카오맵이 열린다(출발 동네와 사람 위치는 찍지 않는다). 태우는 곳을 아직 안 적었으면 가는 곳만 찍는다. 지도 키가 없으면 누가 어디서 타서 어디로 모이는지 선으로 이은 그림(누가 바꾸면 모두의 화면이 바로 바뀜). 운전하는 사람마다 차 하나, 안 고르면 저절로 나뉜다. 차마다 태우는 곳·시간과 카카오맵 링크, 기차로 따로 가면 "따로 가요". 기름값은 그 차에 탄 사람끼리 |
| 영수증·정산 | 떠나기 전 영수증은 "하준 님 예상"으로 미리 보는 금액이고, 다녀온 뒤에는 적은 돈으로 센 "하준 님 몫"이다. 실제로 보낼 돈은 정산 맨 위에 "나는 10,600원 받아요"와 그 셈(내 몫, 먼저 낸 돈, 보낸 돈)으로 먼저 보이고, "내 몫 풀어 보기"를 펴면 숙소·교통·식비·술마다 모두 얼마에 내 몫 얼마인지 나온다. 교통비나 술값이 0원이면 까닭을 적고, 따로 가는 걸로 잘못 눌러 둔 사람은 거기서 바로 고친다. 아래에 누가 누구에게 얼마가 나온다(나눌 사람 고르기, 보냈어요·받았어요). 보낼 돈은 100원 단위로 맞춘다. 송금은 각자 쓰는 앱으로 하고, 보낸 사람이 "보냈어요"만 누르면 그 줄이 빠진다(계좌번호·송금 링크는 안 받는다). 쓴 돈은 주유·톨비·마트 같은 칩 한 번에 종류와 메모가 찬다. 방장·총무는 "낸 사람"을 골라 앱을 안 여는 친구가 낸 돈도 대신 적는다. 정산 글 끝 링크는 로그인 없이 금액만 보는 화면(`/s/코드`). 돈 적는 칸은 보낼 돈 바로 아래에 있고 끝난 송금은 맨 아래다. 인터넷이 끊긴 동안 적은 돈은 그 기기에 두었다가 이어지면 올린다 |
| 내 할 일 | 방장에게는 정할 때가 된 것만(규칙은 처음부터, 모이는 곳은 출발 일주일 전부터) 먼저. 방 개요에 내 역할, 사고 쓴 돈 적을 장보기, 보낼 돈·받을 돈, 안 한 숙소 표를 한 장으로(안 낸 회비는 바로 아래 회비 상자에). 누르면 그 화면. 방장 화면에서 회비 걷기와 모이는 곳은 정하기 전까지 "필요할 때만" 상자의 단추로만 두고, 누르면 열린다(모이는 곳은 출발 일주일 전부터 저절로 열림). 설문 전 참여자는 다음 할 일·회비·사람만 보이고 모이는 곳·규칙·준비 상황은 "보기"로 펼친다. 참여자 화면의 사람 목록은 다섯 명까지 보이고 나머지는 "N명 더 보기" |
| 여행 단계별 개요 | 떠나기 전·전날·여행 중·다녀온 뒤에 따라 지금 쓰는 상자만. 방 뽑기는 전날부터, 전날과 여행 중에는 차 상자가 맨 위로 오고 휴대폰에서는 규칙·사람 목록을 접는다. 이튿날부터는 차·방 뽑기와 다 낸 회비 상자도 접는다. 만나는 곳은 내가 타는 차의 시간·장소로 보이고, 하루 늦게 오는 사람에게는 "나는 15일(금)에 가요"로 바뀐다. 전날부터 숙소 이름과 지도 링크가 맨 위 상자에 있고, 마지막 날에는 "정산 보기"가 붙는다. 전날에는 방장이 모일 시간·장소와 준비물을 한 번에 알린다. 출발 당일 운전자에게는 맨 위에 "출발했어요"·"곧 도착해요"가 나와 내 차에 탈 사람에게만 알린다. 여행 중에는 "쓴 돈 적기"가 맨 위, 다녀온 뒤에는 정산·2탄만 남는다(보낼 돈이 남았으면 맨 위 큰 단추가 송금). 방장이 날짜·최종 숙소를 정하면 "단톡에 알리기" 띠가 뜬다. 당일치기 방은 숙소 탭·숙소 준비 줄·방 뽑기·설문의 숙소 조건을 숨긴다(당일로 바꾸기 전에 올린 숙소가 있으면 남긴다) |
| 콕 찌르기 | 누구나 사람마다 누르는 단추와 방장의 "N명 콕 찌르기". 누르면 찔린 사람이 방 화면을 열 때 맨 위에 "민지 님이 콕: 숙소 한 표 남았어요 [바로 하기]"가 뜬다(화면을 열어 둔 사람은 실시간). 여러 일로 찔려도 띠는 하나이고 일마다 단추가 붙는다. 그 일을 끝내면(설문을 내거나 숙소가 정해지면) 저절로 사라진다. 같은 사람을 같은 일로는 한 시간에 한 번, 사흘 지나면 안 보인다. 앱을 안 여는 친구에게는 띠의 단추로 단톡 글(남은 것과 그 화면 주소)을 한 번 더 보낸다. 나와 이름만 넣은 사람은 빼고 센다. 정산 화면에서는 돈 받을 사람이 아직 안 보낸 사람을 찌른다 |
| 카톡으로 바로 보내기 | `KAKAO_TALK=true` 이고 이름 메뉴의 "카톡으로 알림 받기"나 콕을 받은 자리의 "다음엔 카톡으로 받기"(누르면 무엇이 오고 가는지 먼저 알린다. 취소하면 그 기기에서는 콕 자리에서 다시 권하지 않는다)로 동의한 사람이 누르면 진짜 카카오톡이 본인 이름으로 간다. 콕 찌르기, 날짜·숙소·코스를 정한 뒤 알리기, 역할·장보기·정산 글이 다 같은 길이다. 할 일이 여럿 남은 친구에게도 카톡은 하나만 가고, 못 보낸 친구 몫은 띠의 단톡 글로 남는다. 안 켠 사람과 손님은 전처럼 공유 창이나 복사다. 켠 사람은 이름 메뉴의 "카톡 알림 끄기"로 언제든 끈다. 카카오 심사 전이라 콘솔 앱 멤버끼리만, 하루 30건까지다 |
| 카톡 자동으로 보내기 | 방장이 개요 "필요할 때만"에서 한 번 켜면 아무도 안 눌러도 사람마다 필요한 것만 간다. 사흘 전 저녁 7시 남은 할 일(설문·숙소 표·회비, 단추가 그 일을 하는 화면을 바로 연다), 전날 저녁 7시 모이는 곳·탈 차·숙소·챙길 것·첫날 코스, 당일 아침 8시 출발 알림(9시 전에 모이면 건너뜀), 다녀온 다음 날 11시 보낼 돈. 늦게 오는 사람은 자기가 오는 날에 맞춰 받고, 할 말이 없거나 그날 손으로 이미 알린 사람에게는 안 간다. 방장 이름으로 가고 방장 본인 것은 나와의 채팅으로 간다 |
| 고르는 것 줄이기 | 꼭 필요한 것만 먼저 묻고 나머지는 단추 하나 뒤에 접어 둔다. 월말에 달력을 열면 누를 날이 많은 다음 달부터 보이고, 교통비 상자는 역할이 정해진 뒤에 나온다. 설문의 숙소 질문은 끌리는 종류 하나와 없으면 아쉬운 것만 누르고, 회비·모이는 곳·방 규칙은 정할 때만 칸이 열린다. 숙소는 링크만 붙이면 되고 이름을 못 읽었을 때만 직접 적는 칸이 열린다 |
| 처음 온 사람 안내 | 방 개요 위에 여행 준비 네 단계(친구 부르기·설문·역할·숙소·정산)를 줄로 보여 지금 어디인지 표시한다(떠나기 전까지만). 아직 혼자인 방장에게는 초대와 내 설문만 보이고 나머지는 접는다. 초대 화면에는 들어가면 할 일 세 단계, 설문 첫 장에는 "1분이면 끝, 역할은 저절로" 한 줄 |
| 같은 사람 합치기 | 카톡 안 브라우저로 들어왔다가 크롬으로 다시 오면 생기는 "민재(2)"를 방장이 "같은 사람" 한 번으로 원래 손님 자리에 합친다 |
| 2탄 방 | 다녀온 뒤 같은 사람·같은 규칙으로 다음 여행 방을 한 번에. 설문은 지난번에 낸 내 답이 채워져 있어 그대로면 "지난번이랑 똑같아요" 한 번으로 낸다(날짜는 새로). 누가 눌러도 방장은 지난 방 방장 그대로이고, 다녀오기 전(끝난 날 전)에는 열리지 않아 2탄에서 바로 3탄을 찍어 낼 수 없다 |
| 개인정보·탈퇴 | 개인정보처리방침(받는 것·쓰는 곳·두는 기간·밖으로 보내는 곳)과 이용약관. 탈퇴하면 혼자 있던 방은 지우고 같이 있던 방은 나가기(방장이면 넘김), 계정·로그인 기억은 지운다. 탈퇴는 숨기지 않는다: 첫 화면 내 여행방 목록 아래와 방 화면 머리에 로그아웃 옆으로 "탈퇴"가 있고, 처리방침의 탈퇴 절은 로그인 안 해도 보인다(단추만 로그인 뒤). 이유를 묻거나 본인 확인을 더 하지 않는다(개인정보 보호법 제38조 제4항, 공정위 다크패턴 가이드라인). 이름만 쓰고 들어온 손님은 로그아웃하면 같은 자리로 못 돌아와서 한 번 묻는다. 끝난 지 1년 지난 방은 매일 새벽 4시에 저절로 지운다 |
| 방 화면 공통 | 이름을 누르면 친구 초대하기·내 여행방 / 글씨 크게 보기(그 기기에만 남는다)·단축키 / 로그아웃·이 방 나가기(혼자면 지우기)·TripMate 탈퇴가 줄로 나뉘어 나온다. 나가는 셋은 되돌리기 쉬운 것부터다. 탭 줄은 스크롤해도 위에 붙는다. 1~9 탭 옮기기, `/` 물어보기, `?` 단축키 보기, Esc 로 열린 것 닫기. 설명은 제목 옆 `?` 를 눌러야 펴진다 |
| 소개 페이지 | 위쪽 "로그인"으로 다시 온 사람이 방 주소 없이 들어온다(로그인돼 있으면 서버가 처음부터 여행 가방 단추로 그려 새로고침해도 "로그인"이 비치지 않고, 누르면 머리 밑에 내 방 목록이 펼쳐진다. 방은 셋만 보이고 "방 N개 더 보기"(창을 다시 열면 또 셋부터), 배지는 할 일 있는 방 수이고 9를 넘으면 "9+", "여러 방 한 번에 나가기"를 누르면 방을 골라 한 번에 나간다. 혼자 있는 방은 나가면 지워진다고 먼저 묻는다. 목록 아래에 누구로 들어와 있는지·탈퇴·로그아웃). 첫 화면은 제주 항구 드론 영상(사진이 먼저 뜨고 재생되면 서서히 바뀜, 움직임 줄이기·데이터 절약이면 사진만)을 화면 가득 깔고 가운데 큰 문구 하나, 그 아래로 겨울 펜션 계획으로 시끄러운 단톡방 휴대폰이 올라온다(초대 카드가 9초 안에 나온다. PC 는 휴대폰 양옆에 운전·총무·숙소 결과 카드). 이어서 할 일 세 칸(방 만들기·단톡방에 링크·1분 설문), 실제 앱을 1분 동안 천천히 눌러 가는 영상(단계 여덟 개를 누르면 거기부터, 영상을 누르면 멈추고 멈춘 동안만 가운데 재생 표시), 카톡 투표 VS TripMate, 8명이 가평에 다녀온 이야기 일곱 장(휴대폰 속은 그림이 아니라 체험 방 화면 그대로다. 손가락이 먼저 한 번 눌러 보여 주고, 그다음은 보는 사람이 직접 누른다. 콕 찌르기와 출발 전날은 잠금 화면에 카톡이 오는 모습까지 보인다. 카톡 자동 보내기는 카카오 심사 전이라 이야기 아래에 "준비 중"이라고 적는다. PC 는 스크롤하면 휴대폰은 제자리에 있고 화면만 바뀜, 휴대폰은 글과 화면이 한 카드라 어디를 밀어도 넘어가고(글씨가 읽히게 크게 두고 아래는 카드 끝에서 자른다) 그동안 아래에 떠 있는 "우리 방 만들기"는 숨는다. 아래로 읽는 동안은 머리도 비켜 화면이 넓다), AI 가 하는 일 셋(물어보기·나의 여행 유형·영수증 사진. 그림 대신 앱에 나오는 카드를 제 크기로 보인다), 방 규칙 셋(휴대폰은 이야기처럼 옆으로 넘김. 운전자 기름값·술값·전날 불참 예약금을 N빵과 같은 예시 숫자로 견줌), 자주 묻는 것 열두 개는 "방 만들기 전에"와 "여행 준비부터 다녀와서까지" 두 기둥(휴대폰은 위아래), 끝은 해 질 녘 모닥불 영상 위 "우리 방 만들기". 두 영상은 Pixabay 무료 영상(상업 사용 가능)을 12초로 줄여 이음매 없이 돌린다. 카톡에 붙이면 뜨는 미리보기 그림은 소개 페이지가 `img/og.jpg`(제주 사진에 첫 문구), 초대 링크는 방 여행지 사진 그림 `img/og/invite-가평 같은 지역.jpg`(지역 12곳, 지역이 없으면 철 사진, 여름은 바다)라 받은 친구가 어느 여행인지 바로 안다. 그림 글은 말풍선 크기로 줄어도 읽히게 큰 글자 세 줄만 둔다. 윈도우 "애니메이션 효과"를 끈 PC(움직임 줄이기)에서는 밀려 오고 커지는 움직임만 빼고, 말풍선이 하나씩 뜨고 절이 서서히 나타나는 것은 남긴다. 첫 문구 다섯 개가 새로고침마다 바뀐다. 절마다 제목과 보여 줄 것이 휴대폰·노트북 한 화면에 들어오게 크기를 화면 높이에 맞춘다. PC·휴대폰 웹앱(홈 화면에 추가) |
| 사람·줄이 많을 때 | 30명 방, 쓴 돈 70줄, 숙소 30개에서도 한 화면이 끝없이 길어지지 않게 접는다. 사람 목록은 5명, 영수증 줄은 최근 10줄, 송금 기록 2건, 숙소 후보는 표 많은 6개, 교통비는 운전하는 차까지 보이고 나머지는 "숙소 24곳 더 보기"처럼 접는다. 이름이 늘어서는 글(설문 안 한 사람, 받을 사람)은 "민지, 도윤, 서연 외 4명"으로 줄이고 단톡에 보내는 글에만 다 적는다. 긴 방 이름·숙소 이름은 두 줄에서 자르고, 띄어쓰기 없는 긴 낱말도 공유 그림 폭을 넘지 않게 나눈다 |
| 누를 때 반응 | 상자 단추는 누르면 살짝 들어가고, 글자·동그라미 단추와 달력 날짜는 누르는 동안 흐려진다. 마우스를 올리면 색이나 테두리가 바뀐다(손가락으로 쓰는 기기에서는 뺀다). 지우기·나가기·방장 넘기기·초대 링크 새로 만들기·탈퇴는 브라우저 기본 창 대신 앱 모양 확인창(휴대폰은 아래 시트, PC 는 가운데)으로 묻고, 위험한 일은 처음 초점이 "취소"에 있다. 알림 한 줄(토스트)은 아래에서 살짝 올라오고 서서히 사라진다. 휴대폰에서 글자 단추끼리는 누르는 자리가 겹치지 않게 24px 떨어뜨린다. 방 탭을 옮기면 머리는 그대로 두고 본문만 살짝 떠오르며, 물어보기 창은 단추가 커져서 열리고 닫으면 그 단추로 돌아간다. 메뉴는 누른 단추 모서리에서 펴지고, 입력칸은 단추 밑에서 펼쳐지고, 역할 카드·숙소 순위는 옮긴 자리로 미끄러진다. 첫 화면은 사진이 천천히 다가오고, 절 제목은 단어마다 흐릿하다 또렷해지고 카드는 차례로 올라온다. 위에 붙은 머리·탭 줄은 살짝 비치고, 정산 총액·내 금액과 장보기 쓴 돈은 바뀔 때 숫자가 굴러 올라온다(움직임 줄이기를 켠 PC·휴대폰에서는 빠진다) |

카톡은 투표와 1/N 을 한다. TripMate 는 왜 그 사람이 그 역할인지, 우리 규칙대로 누가 누구에게 얼마인지를 보여 준다.

## 바로 실행

JDK 17 이상만 있으면 된다. DB 는 메모리 H2 라 설치할 것이 없다.

1. IntelliJ 로 저장소 폴더를 열고 Gradle 을 불러온다
2. `secrets.properties` 에 카카오 REST 키를 넣는다(아래 카카오 절). 서비스와 같은 카카오 로그인 하나로 들어간다
3. 오른쪽 위 실행 메뉴 **`tripmate`** ▶ 뒤 http://localhost:8080 에서 방을 만든다

```bash
./gradlew bootRun
```

서버를 다시 켜면 데이터는 처음으로 돌아간다(배포는 아래 배포 절의 prod 프로필로 Postgres 에 둔다). 로그인 없이 화면만 보려면 http://localhost:8080/demo (체험 방. 하준이 되어 투표·장보기·콕 찌르기·전날 카톡·정산을 차례로 눌러 본다. 탭과 상자 차례는 실제 방과 같고, 서버가 있어야 되는 단추는 누르면 진짜 방에서 어떻게 되는지 알려 준다. 저장하지 않아 새로고침하면 처음으로). 실시간은 카카오 계정 둘로 창을 두 개 띄우면 보인다.

DB 표를 보려면 환경 변수 `H2_CONSOLE=true` 로 켜고 http://localhost:8080/h2-console 에서 JDBC URL `jdbc:h2:mem:tripmate`, 사용자 `sa`, 비밀번호 빈칸으로 Connect. 배포에서는 꺼져 있어 이 주소가 없다.

## API

데이터는 모두 `/api/**` 에서 JSON 으로 주고받는다. 화면(Thymeleaf)의 jQuery `$.ajax` 가 부른다.
모든 방 API 는 로그인 안 했으면 **401**, 그 방 참여자가 아니면 **404**(방이 있는지도 알려 주지 않는다).
GET 이 아닌 `/api` 요청은 `X-Requested-With` 머리글이 있어야 받고, 없으면 **403** 이다. 화면의 `api()`(common.js)가 붙인다. 다른 사이트의 form 은 이 머리글을 못 붙여서 로그인된 사람 몰래 방을 바꾸지 못한다. 로그인 유지 쿠키는 쓸 때마다 바뀌고, 이미 바뀐 옛 쿠키가 20초 넘어 다시 오면 훔친 것으로 보고 그 계정의 로그인 유지를 모두 끊는다. 기억 쿠키(`tm_remember`)도 세션 쿠키처럼 `SameSite=Lax` 다.

| 기능 | HTTP 메소드 | 경로(URI) | 응답 | 실패조건 | 담당 |
|---|---|---|---|---|---|
| 로그인 버튼 고르기 | GET | `/api/auth/options` | 200 `{"kakao": true}` | | 박재현 |
| 내 정보 | GET | `/api/me` | 200 `{"id": 2, "nickname": "민지", "guest": false}` | 로그인 안 했으면 401 | 박재현 |
| 로그아웃 | POST | `/api/logout` | 204 | | 박재현 |
| 탈퇴 | DELETE | `/api/me` | 204, 세션·로그인 기억 쿠키도 끊는다 | 로그인 안 했으면 401 | 문지훈 |
| 카톡 알림 끄기 | DELETE | `/api/me/kakao-talk` | 204, 카카오에 친구목록·메시지 동의 철회까지 보낸다 | 로그인 안 했으면 401, 카카오가 답하지 않으면 503 | 문지훈 |
| 카카오 연결 해제 웹훅 | GET·POST | `/kakao/unlink` | 200 (카카오가 `user_id` 를 보내면 그 계정을 탈퇴와 똑같이 지운다. 없는 사람이어도 200)<br>요청 머리글 `Authorization: KakaoAK {대표 어드민 키}` | 어드민 키가 틀리면 401, 서버에 `KAKAO_ADMIN_KEY` 가 없거나 빈칸이면 404 | 문지훈 |
| 여행방 만들기 | POST | `/api/trips` | 201 방 JSON(만든 사람이 방장)<br>요청 `{"title": "겨울 펜션", "destination": "가평", "startDate": "2027-01-15", "endDate": "2027-01-17"}` | 여행 이름이 비거나 도착일이 출발일보다 앞이면 400, 내가 방장인 진행 중 방이 이미 20개면 400, 손님이면 403 | 박재현 |
| 여행방 보기 | GET | `/api/trips/{id}` | 200 `{"id": 1, "title": "...", "inviteCode": "...", "meId": 2, "members": [...]}` | | 박재현 |
| 방 지우기 | DELETE | `/api/trips/{id}` | 204 (설문·역할·숙소·장보기·정산이 같이 지워지고 되돌릴 수 없다. 보던 사람은 SSE `deleted` 로 첫 화면으로) | 방장이 아니면 403, 방이 없으면 404 | 문지훈 |
| 손님으로 참여(로그인 없이) | POST | `/api/invites/{inviteCode}/guest` | 200 `{"tripId": 1}`, 손님 계정이 생기고 로그인·기억 쿠키(`tm_remember`, 60일)<br>요청 `{"name": "민재"}` | 이름 비거나 20자 넘음 400, 코드 틀림 404, form 전송 415, 한 방 손님 30명·같은 곳 한 시간 40번(틀린 코드로 한 것도 센다)·서버 전체 한 시간 600번(맞는 코드만 센다) 넘음 429 | 박재현 |
| 초대 링크로 참여 | POST | `/api/invites/{inviteCode}` | 200 `{"tripId": 1}` (이미 있으면 그대로, 스스로 나갔던 사람은 돌아온다) | 코드가 틀리면 404, 방장이 뺀 사람 403 | 박재현 |
| 이름만 넣기 | POST | `/api/trips/{id}/members` | 201 방<br>요청 `{"name": "할머니"}` (계정 없는 자리. 설문·역할·날짜에서는 빠지고 1인 금액·정산에만 들어간다. 나중에 본인이 들어오면 합치기로 이 자리에 붙인다) | 방장이 아니면 403, 빈 이름·20자 넘음 400, 한 방 10명 넘음 429 | 박재현 |
| 초대 링크 새로 만들기 | POST | `/api/trips/{id}/invite-code` | 200 `{"inviteCode": "..."}`, 옛 링크는 404 | 방장이 아니면 403 | 박재현 |
| 바뀜 알림 (SSE) | GET | `/api/trips/{id}/events` | `event: change` `data: roles` \| `members` \| `stays` \| `dates` \| `trip` \| `shopping` \| `settle` \| `deleted`, 15초마다 `ping`. 화면은 0.3초 안에 온 알림을 모아 한 번만 다시 읽는다 | | 박재현 |
| 설문 저장 | PUT | `/api/trips/{id}/members/{memberId}/survey` | 200 저장한 설문<br>요청 `{"activity": "INDOOR", "planning": "PLANNER", "hasCar": true, ..., "want": ["PHOTO"], "stayType": "PRIVATE_HOUSE", "preferences": {"PRIVATE_BBQ": 5}, "wish": "새벽에 별 보기"}`(wish 는 60자까지, 안 적어도 된다) | activity·planning 이 없거나 점수가 1~5 밖이면 400<br>남의 설문이면 403 | 문지훈 |
| 나의 여행 유형 | POST | `/api/trips/{id}/members/{memberId}/survey/type` | 200 `{"name": "즉흥 모험가", "line": "...", "tags": ["밖 활동", "즉흥"], "ai": false}`(ai=false 면 설문 규칙 9가지, AI 가 실패해도 이것). AI 가 지은 것은 저장해 두고 다음부터 AI 를 부르지 않는다. `?again=true` 면 새로 지어 저장한다 | 남의 것 403, 설문 전 404, 한 사람 한 시간 AI 20번(손님 5번)·한 방 60번 넘음 429 | 문지훈 |
| 물어보기 켜짐 | GET | `/api/trips/{id}/assistant` | 200 `{"enabled": true, "left": 18, "perHour": 20}`(AI 키가 없으면 enabled false, 화면은 안내만. perHour 는 손님이면 5. left 는 이번 한 시간에 더 물을 수 있는 수로, 내 남은 수와 방 전체 남은 수(한 시간 60번) 중 적은 쪽) | 방 사람이 아니면 403 | 문지훈 |
| 물어보기 | POST | `/api/trips/{id}/assistant` | 200 `{"answer": "민지 님은 장보기 담당이라 ...", "message": null, "actions": [{"title": "쓴 돈 96,000원", "detail": "식비 · 고기", "button": "적기", "method": "POST", "path": "/expenses", "body": {...}}]}`(키가 없으면 answer null + message. actions 는 사람이 눌러야 불리는 단추로, 이 API 는 아무것도 저장하지 않는다)<br>요청 `{"question": "나 뭐 챙겨?", "history": [{"question": "...", "answer": "..."}]}`(앞 문답 3개까지, 서버는 저장하지 않음). Claude 가 읽기 전용 도구 11개(방 개요·차·교통비·날짜·역할·숙소·장보기·정산·여행 유형과 하고 싶은 것·숙소 찾기·숙소 근처)와 단추를 만드는 도구 36개(`assistant-tools.json`)를 여섯 번까지 오가며 골라 부른다. 단추의 method 가 GET 이면 그 화면을 열고, CLICK 이면 이름 메뉴의 단추(path)를 대신 누른다. 초대 코드·이동 제약·출발 동네·적어 둔 숙소 메모는 보내지 않는다. 도구를 여러 번 불러도 질문 하나로 센다 | 질문이 비거나 1000자 넘음 400, 한 사람 한 시간 20번(손님 5번)·한 방 60번 넘음 429, 서버 전체 하루 토큰 한도 넘음 429, AI 가 응답 못 함 503 | 문지훈 |
| 설문 보기 | GET | `/api/trips/{id}/members/{memberId}/survey` | 200 설문(본인·방장이 아니면 `mobilityLimited` 칸이 빠진다) | 설문 전이면 404 | 문지훈 |
| 지난 설문 채우기 | GET | `/api/trips/{id}/members/{memberId}/survey/last` | 200 2탄이면 1탄에서 낸 내 설문(저장하지 않고 화면 칸만 채운다). 지난 방이 없거나 그때 설문을 안 냈으면 204 | 남의 것이면 403 | 문지훈 |
| 역할 보드 | GET | `/api/trips/{id}/roles` | 200(다 답했는데 차 있는 사람이 없으면 운전 `required` 는 false) `{"roles": [...], "assignments": [{"roleId": 4, "memberId": 2, "reasons": ["차가 있어서"], "version": 0}]}` | | 문지훈 |
| 역할 추천 | POST | `/api/trips/{id}/roles/recommend` | 200 새 보드(손으로 옮긴 것도 다시 짠다. 저절로 나눌 때는 손으로 옮긴 카드를 그대로 둔다) | 방장이 아니면 403 | 문지훈 |
| 교통비 계산 | GET | `/api/trips/{id}/roles/travel` | 200 `{"goal": "숲속 독채 펜션", "legs": [{"name": "재현", "driver": true, "km": 62, "minutes": 70, "toll": 3200, "fuel": 8800}], "perPerson": 6000, ...}` | 키가 없으면 200 + `message` 안내 | 문지훈 |
| 역할 더하기 | POST | `/api/trips/{id}/roles` | 201 보드<br>요청 `{"title": "설거지", "required": false, "capacity": 2, "tasks": ["저녁 설거지"]}` | 방장이 아니면 403, 역할이 12개 넘거나 이름이 비거나 정원이 1~8 밖이면 400 | 문지훈 |
| 역할 고치기 | PATCH | `/api/trips/{id}/roles/{roleId}` | 200 보드<br>요청은 더하기와 같다(칸을 다 보낸다) | 방장이 아니면 403, 검사에 걸리면 400, 역할이 없으면 404 | 문지훈 |
| 역할 지우기 | DELETE | `/api/trips/{id}/roles/{roleId}` | 204 (그 역할에 있던 사람은 미배정으로) | 방장이 아니면 403, 역할이 없으면 404 | 문지훈 |
| 역할 카드 옮기기 | PATCH | `/api/trips/{id}/roles/assignments/{memberId}` | 200 보드<br>요청 `{"roleId": 4, "version": 0}` (roleId null = 미배정) | 그 사이 누가 옮겼으면(version 다름) 409, 방장이 아닌데 총무 자리로 옮기거나 총무를 빼면 403 | 문지훈 |
| 숙소 목록·그룹 취향 | GET | `/api/trips/{id}/stays` | 200 `{"amenities": [...], "stayTypes": [{"key": "PRIVATE_HOUSE", "label": "독채", "count": 5}], "preferences": {"DETACHED": {"avg": 4.5, "min": 3, "mustCount": 2}}, "surveyed": 3, "stays": [...]}` | | 김현수 |
| 숙소 링크 미리보기 | POST | `/api/trips/{id}/stays/preview` | 200 `{"title": "가평 무지개 독채펜션", "imageUrl": "https://...", "price": 238640, "amenities": ["DETACHED"], "photoFromMap": false, "aiFilled": false}`(사진은 https 만, 아니면 null. 1박 값이나 조건을 낱말로 못 찾았고 AI 키가 있으면 AI 가 페이지 공개 소개 글(2000자까지)을 읽고 빈 칸만 채운다(`aiFilled: true`). 값은 글에 그 숫자가 적혀 있을 때만 받고, 조건은 7가지 안에서만. AI 한도에 걸리거나 실패하면 낱말로 찾은 그대로 준다)<br>요청 `{"url": "https://...", "title": "브룩5"}` 또는 지도 앱 공유 글 통째(`"[카카오맵] 가평 숲속펜션 ... https://kko.to/x"`), 이름은 공유 글에서 꺼낸다. 사이트마다 따로 맞추지 않고 이름은 숙소 구조화 데이터(schema.org) → og 태그 → `<title>` → 공유 글 → 적은 `title` 차례, 사진이 없으면 그 이름으로 카카오맵 숙박 장소를 찾아 대표 사진을 쓴다(`photoFromMap: true`, 방 지역에 있고 이름이 겹칠 때만) | 글 안에 `http(s)://` 링크가 하나도 없으면 400, 한 방에서 한 시간에 60번 넘게 읽으면 429(숙소 올리기도 같이 센다) | 김현수 |
| 말로 숙소 찾기 | POST | `/api/trips/{id}/stays/search` | 200 `{"words": ["독채펜션"], "places": [{"name": "숲속 독채", "address": "경기 가평군 ...", "url": "https://place.map.kakao.com/1", "x": 127.5, "y": 37.8, "minutes": 95}]}`(여섯 곳까지, `minutes` 는 차마다 걸리는 시간의 평균)<br>요청 `{"wish": "바베큐 되는 조용한 독채"}`. AI 가 원하는 말을 지도 검색어로 바꾸고, AI 가 꺼져 있으면 글에 든 숙소 종류로 찾는다 | 비었거나 100자를 넘으면 400, 숙소 링크 읽기와 같이 세어 한 시간에 60번을 넘으면 429 | 김현수 |
| 숙소 추천 | POST | `/api/trips/{id}/stays/recommend` | 200 `{"picks": [{"place": {"name": "숲속 독채", "url": "https://place.map.kakao.com/1", "minutes": 95, ...}, "type": "독채", "likes": 5}], "more": true}`(세 곳까지, `type` 은 숙소 종류, `likes` 는 그 종류가 끌린다고 한 사람 수)<br>요청 `{"seen": []}`. 다른 곳을 볼 때는 이미 본 곳의 `url` 을 `seen` 에 담는다 | 본 곳이 100개를 넘으면 400, 숙소 링크 읽기와 같이 세어 한 시간에 60번을 넘으면 429 | 박재현 |
| 후보 지도 | GET | `/api/trips/{id}/stays/map` | 200 `[{"id": 3, "label": "숲속 독채 펜션", "x": 127.56, "y": 37.82, "minutes": 121}]`(열 곳까지, 지도에서 못 찾은 숙소는 빠진다. `minutes` 는 우리 차들이 걸리는 평균이고, 출발지를 모르면 null) | 로그인 안 했으면 401 | 김현수 |
| 숙소 근처 | GET | `/api/trips/{id}/stays/nearby?kind=MART` | 200 `{"center": {"label": "숲속 독채 펜션", ...}, "places": [{"name": "하나로마트", "meters": 820, ...}]}`(10km 안 다섯 곳, 가까운 순). kind 는 MART·FOOD·CAFE·STORE·GAS, 정한 숙소가 없으면 center 가 null | 없는 kind 면 400 | 김현수 |
| 숙소 올리기 | POST | `/api/trips/{id}/stays` | 201 숙소<br>요청 `{"url": "https://...", "title": "숲속 독채", "price": 240000, "amenities": ["DETACHED"]}` | 링크나 공유 글 안에 `http(s)://` 링크가 없거나 가격이 음수면 400, 숙소가 30개 넘으면 400 | 김현수 |
| 숙소 조건·요금 고치기 | PATCH | `/api/trips/{id}/stays/{stayId}` | 200 숙소<br>요청 `{"amenities": ["DETACHED", "HEATED_POOL"]}` 또는 `{"fee": {"price": 370000, "basePeople": 6, "extraPrice": 20000}}`(보낸 것만 고친다) | 올린 본인·방장이 아니면 403, 숙소가 없으면 404 | 김현수 |
| 숙소 메모 | PUT | `/api/trips/{id}/stays/{stayId}/memo` | 204<br>요청 `{"memo": "입실 3시, 비번은 문자로"}`(방 사람 누구나, 빈 글이면 지움, AI 로 보내지 않는다) | 200자 넘음 400, 다른 방 숙소 404 | 김현수 |
| 숙소 지우기 | DELETE | `/api/trips/{id}/stays/{stayId}` | 204 (그 숙소에 던진 표도 같이 지워진다) | 올린 본인·방장이 아니면 403, 숙소가 없으면 404 | 김현수 |
| 숙소 결정·투표 마감 | PUT | `/api/trips/{id}/stays/chosen` | 204<br>요청 `{"stayId": 3}` (null = 마감 풀기) | 방장이 아니면 403, 숙소가 없으면 404 | 김현수 |
| 숙소 투표 | PUT | `/api/trips/{id}/votes/{memberId}` | 204<br>요청 `{"stayId": 3}` (null = 취소) | 남의 표면 403, 숙소가 없으면 404, 투표가 마감됐으면 409 | 김현수 |
| 내 여행방 | GET | `/api/me/trips` | 200 `[{"id": 1, "title": "...", "memberId": 7, "memberCount": 8, "surveyDone": 5, "host": true, "todo": ["survey"]}]`<br>todo = 내가 안 한 일(invite·survey·dates, 급한 순). 다녀온 방은 빈 목록 | 로그인 안 했으면 401 | 박재현 |
| 날짜 맞추기 판 | GET | `/api/trips/{id}/dates` | 200 `{"memberCount": 8, "responded": 5, "available": {"2027-01-15": [1, 2]}}` | | 문지훈 |
| 내 되는 날 | PUT | `/api/trips/{id}/members/{memberId}/dates` | 200 판<br>요청 `{"dates": ["2027-01-15", "2027-01-16"]}` | 남의 것 403, 지난 날·1년 넘는 날 400 | 문지훈 |
| 날짜 정하기 | PUT | `/api/trips/{id}/period` | 200 방<br>요청 `{"startDate": "2027-01-15", "endDate": "2027-01-17"}` | 방장이 아니면 403, 도착이 출발보다 앞이거나 안 끝난 방을 지난 날짜로 옮기면 400 | 문지훈 |
| 방 규칙 | PUT | `/api/trips/{id}/rules` | 200 방<br>요청 `{"driverPaysFuel": false, "refundNoShow": false, "drinksSeparate": true}` | 방장이 아니면 403 | 문지훈 |
| 카톡 자동 보내기 | PUT | `/api/trips/{id}/auto-talk` | 200 방(`autoTalk` 은 방장에게만 true)<br>요청 `{"on": true}` | 방장이 아니면 403 | 문지훈 |
| 방 이름·지역 고치기 | PUT | `/api/trips/{id}` | 200 방<br>요청 `{"title": "강릉 우정 여행", "destination": "강릉"}` | 방장이 아니면 403, 이름이 비면 400 | 문지훈 |
| 방장 넘기기 | PUT | `/api/trips/{id}/host` | 200 방<br>요청 `{"memberId": 3}` | 방장이 아니면 403, 자기·손님에게 400 | 문지훈 |
| 방·침대 뽑기 | POST | `/api/trips/{id}/room-draw` | 200 방(`roomDraw: {"rooms": [["재현","민지"], ...], "count": 2, "by": "민지"}`)<br>요청 `{"rooms": 2}` | 방 2~6개가 아니면 400 | 문지훈 |
| 당번 뽑기 | POST | `/api/trips/{id}/duty-draw` | 200 방(`dutyDraw: {"duty": "설거지", "name": "도윤", "count": 3, "by": "민지"}`)<br>요청 `{"duty": "설거지"}` | 이름이 비거나 20자를 넘으면 400, 그날 두 명이 안 되면 400 | 문지훈 |
| 차 나누기 | GET / PUT | `/api/trips/{id}/cars`, `/cars/rides/{memberId}`, `/cars/{driverId}/meet` | 200 `{"cars": [{"driverName": "재현", "meetTime": "08:30", "meetPlace": "합정역", "riderIds": [3, 4]}], "separateIds": [8], "stayTitle": "숲속 독채 펜션", "mart": null}`<br>요청 `{"driverId": 1}`(null = 따로 가요), `{"time": "08:30", "place": "수원역"}` | 남의 자리는 방장만 403, 운전자가 다른 차·운전 안 하는 사람 차 400, 태우는 곳은 그 운전자·방장만 403 | 문지훈 |
| 차 지도 | GET | `/api/trips/{id}/cars/map` | 200 `{"goal": {"label": "숲속 독채 펜션", "x": 127.51, "y": 37.83}, "stops": [{"label": "모이는 곳 · 재현 차", "x": 126.91, "y": 37.54, "way": {"km": 88, "minutes": 113, "roadNames": ["경춘로"], "path": [{"x": 126.91, "y": 37.54}]}}]}`<br>`way` 는 숙소까지 차로 가는 길(점 200개까지). 길을 못 찾으면 null 이고 화면은 곧은 선으로 잇는다<br>못 찾은 곳은 빠지고 숙소를 못 찾으면 방 지역 | 로그인 안 했으면 401 | 문지훈 |
| 가는 길에 들를 마트 | PUT / DELETE | `/api/trips/{id}/cars/mart` | 200 차 나누기(위와 같음). DELETE 는 안 들르기<br>요청 `{"name": "OO마트 가평점", "x": 127.51, "y": 37.83}` | 이름이 비거나 우리나라 밖 좌표 400 | 문지훈 |
| 가는 길 마트 찾기 | GET | `/api/trips/{id}/cars/marts` | 200 `{"goal": "숲속 독채 펜션", "marts": [{"name": "하나로마트", "meters": 820, "moreMinutes": 4, ...}]}`(덜 돌아가는 순. 떠나는 곳을 모르면 moreMinutes 가 null) | 방에 없으면 404 | 문지훈 |
| 여행 코스 | GET / PUT | `/api/trips/{id}/course` | 200 `[{"day": 1, "kind": "PLAY", "label": "구경", "name": "수목원", ...}]`<br>요청 `{"stops": [...]}`(통째로 바꾼다. 빈 목록이면 지움) | 바꾸기는 방장이 아니면 403, 20곳을 넘거나 카카오맵 장소 주소가 아니면 400 | 박재현 |
| 여행 코스 추천 | POST | `/api/trips/{id}/course/recommend` | 200 `{"base": "숲속 독채", "slots": [{"day": 1, "kind": "PLAY", "label": "구경", "options": [...]}]}`(저장하지 않는다) | 방장이 아니면 403, 방 지역이 비면 400, 너무 자주 찾으면 429, 지도를 못 쓰면 503 | 박재현 |
| 모일 시간·장소 | PUT | `/api/trips/{id}/meet` | 200 방(`meet: {"time": "08:00", "place": "합정역 2번 출구"}`), 하루 전부터 방 머리에 "내일 08:00 · 합정역 2번 출구" | 방장이 아니면 403, 장소 40자 넘으면 400 | 문지훈 |
| 같은 멤버로 다음 여행 | POST | `/api/trips/{id}/next` | 201 `{"tripId": 7, "created": true, "memberCount": 8}` (이미 있으면 200 같은 방) | 방에 없으면 404, 손님이면 403, 아직 다녀오기 전이면 400, 동시에 겹치면 409 | 문지훈 |
| 나가기·빼기 | DELETE | `/api/trips/{id}/members/{memberId}` | 204 (설문·역할·숙소 표·장보기·정산이 같이 빠짐) | 남을 빼려는 참여자 403, 혼자 남은 방 400, 여행을 떠난 뒤 보낼 돈이 남은 사람 409(나가면 그 몫이 남은 사람에게 넘어가서). 방장이 뺀 사람은 같은 초대 링크로 다시 못 들어오고, 그 방의 정산 받는 링크도 새로 만들 때까지 404 | 문지훈 |
| 장보기 | GET / PUT / DELETE | `/api/trips/{id}/shopping`, `/shopping/plan`, `/shopping/items/{item}` | 200 `{"people": 8, "items": [...], "extras": [...], "spent": 52000, "perPerson": 6500}` | 남이 맡은 줄 409, 범위 밖 400 | 문지훈 |
| 장보기 기본 줄 빼기·다시 넣기 | PUT / DELETE | `/api/trips/{id}/shopping/removed/{item}` | 200 장보기 판(뺀 줄은 `removed`). 방 사람 누구나 | 누가 맡은 줄 빼기 409, 없는 품목 400 | 문지훈 |
| 장보기 직접 더한 줄 | POST / PUT / DELETE | `/api/trips/{id}/shopping/extras`, `/extras/{extraId}`, `/extras/{extraId}/claim` | 201 / 200 장보기 판<br>요청 `{"label": "마시멜로", "quantity": "2봉", "bring": false, "mine": true}`(양은 몰라도 됨. mine 이면 더하면서 내가 맡는다). 맡기·쓴 돈은 PUT `{"amount": 16000}`, 정산에서 모두가 똑같이 나눈다 | 이름 비거나 20자 넘음 400, 30줄 넘음·남이 맡은 줄·맡은 줄 빼기 409, 줄 빼기는 더한 사람·방장 아니면 403 | 문지훈 |
| 콕 찌르기 | POST | `/api/trips/{id}/nudges` | 200 `{"sent": 2, "skipped": 0, "talk": {"connected": true, "sent": 2}}`(한 시간 안에 같은 일로 이미 찔린 사람은 skipped, talk 는 카톡 보내기를 끈 서버거나 손님이면 null, connected 가 false 면 카카오 동의가 먼저)<br>요청 `{"memberIds": [3, 4], "kind": "VOTE"}`, kind 는 할 일 SURVEY·DATES·VOTE·SHOPPING·DUES·SETTLE, 소식 DATES_SET·STAY_SET·ROLES_SET·SHOPPING_SET·SETTLE_SET·COURSE_SET·TRIP_SOON·CAR_LEFT·CAR_NEAR. 카톡에 쓸 글 `talkText`(200자에서 자름)와 카톡은 뺄 사람 `appOnlyIds` 는 없어도 된다 | 방에 없으면 404, 정해진 kind 가 아니거나 memberIds 가 비면 400. 나·이름만 넣은 사람·나간 사람·다른 방 사람은 조용히 건너뛴다 | 문지훈 |
| 받은 콕 | GET / DELETE | `/api/trips/{id}/nudges`, `/nudges/{nudgeId}` | 200 `[{"id": 7, "fromName": "민지", "kind": "VOTE", "news": false, "label": "숙소 한 표", "path": "/stays"}]`(사흘 안), 204(같은 일로 받은 콕을 다 지움) | 남이 받은 콕을 지우면 404 | 문지훈 |
| 같은 사람 합치기 | POST | `/api/trips/{id}/members/{memberId}/merge` | 200 방(새 자리는 나감, 그 계정이 원래 자리로)<br>요청 `{"intoId": 2}` | 방장이 아니면 403, 새 자리가 손님이 아니거나(카카오 계정 자리는 옮기지 않는다) 원래 자리가 손님·이름만 넣은 자리가 아니거나 같은 자리·방장 자리면 409 | 문지훈 |
| 오는 날·가는 날 | PUT | `/api/trips/{id}/members/{memberId}/days` | 200 방<br>요청 `{"arriveOn": "2027-01-16", "leaveOn": null}` (비우면 처음부터 끝까지. 그 밖의 날 쓴 돈은 숙소 말고는 기본으로 안 나눈다) | 남의 것을 방장이 아닌 사람이 바꾸면 403, 여행 날짜 밖·거꾸로 400 | 박재현 |
| 술 마셔요 표시 | PUT | `/api/trips/{id}/members/{memberId}/drinks` | 200 방<br>요청 `{"drinks": false}` (기본은 마심) | 남의 것을 방장이 아닌 사람이 바꾸면 403 | 문지훈 |
| 누가 누구에게 얼마 | GET | `/api/trips/{id}/settlement` | 200 `{"total": 560000, "transfers": [{"fromName": "도윤", "toName": "재현", "amount": 53200}]}` | | 문지훈 |
| 회비 정하기 | PUT | `/api/trips/{id}/dues` | 200 정산 판(`dues: {"amount": 100000, "collectorName": "도윤", "paidIds": [2], "collected": 100000, "pending": true}`)<br>요청 `{"amount": 100000, "collectorId": 3}` | 방장·지금 총무가 아니면 403, 1천 원~1천만 원 밖·방에 없는 사람 400 | 문지훈 |
| 회비 냈어요·되돌리기 | PUT / DELETE | `/api/trips/{id}/dues/paid/{memberId}` | 200 정산 판(몇 번 눌러도 한 번) | 본인·총무·방장이 아니면 403, 총무 본인 400, 회비를 안 정했으면 404 | 문지훈 |
| 정산 받는 링크 | PUT | `/api/trips/{id}/settlement/link` | 200 `{"code": "Z5jq4fKf-iABoZdPWWGhtA"}` (없으면 만들고 있으면 그대로). 화면은 `GET /s/{code}`, 로그인 없이 보낼 줄·낸 돈·끝난 줄만 | 방 사람이 아니면 404, 틀린 코드·지운 방 404 | 문지훈 |
| 보냈어요·받았어요 | POST / DELETE | `/api/trips/{id}/payments`, `/payments/{paymentId}` | 201 / 200 판(끝난 줄은 `payments`, 남은 줄만 `transfers`)<br>요청 `{"fromId": 2, "toId": 1, "amount": 20000}` | 보낸·받은 사람·방장이 아니면 403, 같은 사람·이 방 사람이 아니면 400(나간 사람과의 줄은 된다) | 문지훈 |
| 영수증 사진 읽기 | POST | `/api/trips/{id}/expenses/photo` | 200 `{"amount": 64000, "kind": "FUEL", "memo": "GS칼텍스 가평점"}`(못 읽으면 amount 0, 적지는 않음)<br>요청 `{"image": "/9j/4AAQ..."}`(화면이 긴 변 1600px JPEG 로 줄여 base64, 서버는 저장하지 않음) | JPEG 아님 400, 한 사람(계정) 한 시간 AI 20번(손님 5번)·한 방 60번 넘음 429, 키 없음·AI 응답 못 함 503 | 문지훈 |
| 먼저 낸 돈 적기·지우기 | POST / DELETE | `/api/trips/{id}/expenses`, `/expenses/{expenseId}` | 201 / 200 판<br>요청 `{"kind": "FUEL", "memo": "주유", "amount": 64000}` (kind: STAY·FUEL·FOOD·DRINK·OTHER, `sharerIds` 를 주면 그 사람들끼리만, 안 주면 모두· 규칙이 켜지면 FUEL 은 운전자 빼고, DRINK·장보기 술은 마신 사람끼리. `payerId` 를 주면 그 사람이 낸 돈, 방장·총무만. 판의 `recorderIds` 가 대신 적을 수 있는 사람. `spentOn` 을 주면 그날 아직 안 왔거나 벌써 간 사람은 숙소 말고는 빠진다. `"sameOk": true` 는 같은 돈이 있어도 또 적기) | 같은 사람이 낸 같은 금액이 이미 있으면 409 와 그 줄(장보기에서 적은 돈 포함, `spentOn` 이 서로 다르면 묻지 않음. 화면이 한 번 묻고 `sameOk` 로 다시 보낸다), 금액 0 이하·모두 더해 10억원 넘음 400, 방장·총무가 아닌데 남 이름 403, 남이 적은 것 지우기 403(방장·총무는 됨) | 문지훈 |

API 를 직접 불러 보려면 브라우저에서 카카오로 로그인한 뒤 `JSESSIONID` 쿠키를 IntelliJ HTTP Client 나 Talend API Tester 에 붙인다. 테스트는 `TestLogin`(src/test)이 같은 세션을 바로 만든다.

## 화면

| 화면 | 주소 | 담당 |
|---|---|---|
| 첫 화면(소개·내 여행방) | `/` | 박재현 |
| 체험 방(로그인 없이) | `/demo` | 박재현 |
| 로그인 | `/login?next=...` | 박재현 |
| 여행방 만들기 | `/trips/new` | 박재현 |
| 초대 링크로 들어오기 | `/join/{초대코드}` | 박재현 |
| 방 개요(날짜·규칙·차·사람) | `/trips/{id}` | 박재현 |
| 설문 | `/trips/{id}/survey` | 문지훈 |
| 역할 보드 | `/trips/{id}/roles` | 문지훈 |
| 숙소 | `/trips/{id}/stays` | 김현수 |
| 장보기 | `/trips/{id}/shopping` | 문지훈 |
| 영수증·정산 | `/trips/{id}/receipt` | 문지훈. 돈 적는 칸은 보낼 돈 바로 아래에 있고 끝난 송금은 맨 아래다. 인터넷이 끊긴 동안 적은 돈은 그 기기에 두었다가 이어지면 올린다 |
| 정산 받는 링크(로그인 없이) | `/s/{code}` | 문지훈 |
| 개인정보처리방침(탈퇴 단추) · 이용약관 | `/privacy` · `/terms` | 문지훈 |

## 구조

수업에서 배운 짜임 그대로다. 화면 컨트롤러는 템플릿만 돌려주고, 데이터는 jQuery 가 API 로 읽는다.

```
브라우저 ─GET /trips/1/roles──────▶ RolePageController ─▶ templates/role/roles.html
   │
   └ roles.js $.ajax ─GET /api/trips/1/roles─▶ RoleController ─▶ RoleService ─▶ RoleRepository ─▶ DB
                                                (권한: TripAccess)     (계산)        (JPA)
```

| 무엇 | 쓰는 것 |
|---|---|
| 서버 | Spring Boot 4 · Java 17 · Gradle |
| 화면 | Thymeleaf · HTML · CSS · jQuery |
| DB | Spring Data JPA · H2(로컬) / PostgreSQL(배포) |
| 로그인 | Spring Security + 카카오 OAuth2, 세션 쿠키 |
| 실시간 | SSE(`SseEmitter`) |
| AI | Claude 메시지 API 를 RestTemplate 으로(SDK 없이, `ClaudeClient`). 모델 `claude-opus-5-5`(`AI_MODEL` 로 바꿈), 키가 없으면 꺼진다 |

```
src/main/java/com/tripmate/   층 폴더 일곱 개. 클래스 이름이 기능 이름으로 시작한다
  controller/  20  화면(XxxPageController)·JSON(XxxController)
  service/     30  계산·트랜잭션(XxxService), 기능 사이 이벤트, 돈 올림(Money)
  repository/  19  DB(Spring Data JPA)
  entity/      28  표마다 하나와 칸에 쓰는 enum
  dto/         11  기능마다 XxxDto 하나(record)
  component/   12  바깥 부르기(카카오·오피넷·Claude)·권한 확인·SSE·매일 도는 부품
  config/       5  보안·로그인 유지·RestTemplate·409 처리(GlobalExceptionHandler)
  기능별 주인: 박재현 Course·Trip·Member·AppUser·Auth·Login·Guest·Kakao, 문지훈 Survey·Role·Car·Travel·Mart·Shopping·Settle·Dues·Assistant·Claude·Legal·Reminder·TripCleanup·TripStats·AuthService(탈퇴), 김현수 Stay·Vote·LinkPreview
src/main/resources/
  application.yaml  설정(비밀값은 secrets.properties·환경변수), application-prod.yaml 배포 때 덮는 값
  templates/   화면. 기능별 폴더 + fragments/common.html(공통 머리·탭)
  static/      js/(화면마다 하나 + common.js, 지도 places.js, 달력 dates.js, 코스 course.js), css/style.css
```

## 설계

소프트웨어공학에서 배운 순서대로 요구사항 → 유스케이스 → 구조 → DB → 클래스 → 시퀀스 → 상태를 그렸다.

| 보고 싶은 것 | 그림 |
|---|---|
| 무엇을 만들었나 | [요구사항](#요구사항) |
| 누가 무엇을 하나 | [유스케이스](#유스케이스) |
| 요청이 어디를 지나가나 | [시스템 구조](#시스템-구조) |
| 무엇을 저장하나 | [데이터베이스](#데이터베이스) · [표와 관계](#표와-관계) |
| 클래스가 어떻게 나뉘나 | [클래스](#클래스) |
| 한 기능이 어떤 순서로 도나 | [시퀀스](#시퀀스) |
| 방과 참여자가 어떻게 바뀌나 | [상태](#상태) |
| 역할을 어떻게 정하나 | [역할 추천](#역할-추천) |

### 요구사항

| 번호 | 요구사항 | 담당 |
|---|---|---|
| REQ-01 | 카카오로 로그인하고 로그아웃한다 | 박재현 |
| REQ-02 | 여행방을 만들면 방장이 된다 | 박재현 |
| REQ-03 | 초대 링크로 들어온다(이름만 써도 된다) | 박재현 |
| REQ-04 | 방 참여자만 그 방을 본다 | 박재현 |
| REQ-05 | 방장은 방 정보를 고치고 방을 지운다 | 박재현 |
| REQ-06 | 참여자는 나가고, 방장은 참여자를 뺀다 | 박재현 |
| REQ-07 | 설문은 본인 것만 쓰고 고친다 | 문지훈 |
| REQ-08 | 이동이 불편한 사정은 본인과 방장만 본다 | 문지훈 |
| REQ-09 | 설문이 두 명 모이면 역할이 저절로 나뉘고, 방장은 처음부터 다시 추천받는다 | 문지훈 |
| REQ-10 | 역할 카드를 옮긴다. 동시에 옮기면 늦은 쪽이 막히고, 총무는 방장만 넣고 뺀다 | 문지훈 |
| REQ-11 | 남이 바꾼 것이 새로고침 없이 보인다 | 문지훈 |
| REQ-12 | 방장은 역할을 더하고 고치고 지운다 | 문지훈 |
| REQ-13 | 숙소 링크를 올리면 제목·사진·조건이 채워진다 | 김현수 |
| REQ-14 | 한 사람 한 표로 투표하고, 방장이 정하면 마감된다 | 김현수 |
| REQ-15 | 조건마다 평균과 가장 낮은 점수를 본다 | 김현수 |
| REQ-16 | 올린 사람과 방장은 숙소를 고치고 지운다 | 김현수 |
| REQ-17 | 그룹 취향을 방사형 차트로 본다 | 김현수 |
| REQ-18 | 차의 거리·시간·통행료·기름값과 1인 교통비를 본다 | 문지훈 |
| REQ-19 | 설문 끝에 나의 여행 유형을 본다 | 문지훈 |
| REQ-20 | 물어보면 이 방 정보로 답하고, 시킨 일은 단추로 채워 준다 | 문지훈 |
| REQ-21 | 처리방침·약관을 로그인 없이 보고 언제든 탈퇴한다 | 문지훈 |
| REQ-22 | 끝난 지 1년 지난 방은 지워진다 | 문지훈 |

날짜 맞추기·장보기·회비·정산은 처음 요구사항을 정한 뒤에 더했다. 맨 위 기능 표에 있다.

### 유스케이스

방장은 참여자가 하는 일을 다 하고 몇 가지를 더 한다.

```mermaid
flowchart LR
    member[참여자]
    host[방장]
    outside[[카카오]]
    ai[[Claude]]
    subgraph TripMate
        join([초대 링크로 들어오기])
        survey([설문하기])
        dates([되는 날 누르기])
        move([역할 카드 옮기기])
        vote([숙소 올리기·투표])
        shop([장보기 맡기])
        settle([쓴 돈 적기·정산])
        ask([물어보기])
        create([여행방 만들기])
        recommend([역할 추천받기])
        decide([날짜·숙소·총무 정하기])
        manage([사람 빼기·방장 넘기기])
    end
    member --- join & survey & dates & move & vote & shop & settle & ask
    host --- create & recommend & decide & manage
    host -. 참여자 일도 한다 .-> member
    join --- outside
    ask --- ai
```

### 시스템 구조

```mermaid
flowchart LR
    subgraph 브라우저
        page[Thymeleaf 화면]
        js[jQuery]
    end
    subgraph 서버["Spring Boot (Railway)"]
        security[Spring Security<br>로그인·다른 사이트 요청 막기]
        controller[Controller<br>TripAccess 로 방 권한 확인]
        service[Service<br>계산·트랜잭션]
        repository[Repository<br>Spring Data JPA]
        events[TripEvents<br>SSE]
        client[component<br>바깥 부르기]
    end
    db[(PostgreSQL<br>로컬은 H2)]
    kakao[[카카오<br>로그인·지도·길찾기]]
    opinet[[오피넷<br>기름값]]
    claude[[Claude<br>물어보기·영수증]]

    page --> security
    js -- "/api JSON" --> security --> controller --> service --> repository --> db
    service -- 바뀜 알림 --> events -- "event: change" --> js
    service --> client --> kakao & opinet & claude
```

### 데이터베이스

| 어디서 | DB | 표 만들기 | 데이터 |
|---|---|---|---|
| 내 컴퓨터·시험 | H2(메모리) | 뜰 때 엔티티대로 새로 만든다(`create-drop`) | 서버를 끄면 사라진다 |
| 배포(Railway) | PostgreSQL | 엔티티와 맞는지 검사만 한다(`validate`). 새 칸은 `schema-postgres.sql` 이 더한다 | 계속 남는다 |

코드는 둘이 같다. 어느 DB 에 붙을지는 `DB_URL`·`DB_USER`·`DB_PASSWORD` 환경 변수로 정한다([배포](#배포)).

### 표와 관계

엔티티 19개가 표 19개다. 한 장에 다 그리면 선이 엉켜서 둘로 나눴다. 가운데는 늘 `TRIP`(방)과 `MEMBER`(그 방의 참여자)다. 칸은 관계와 규칙에 필요한 것만 적었다.

**사람·역할·숙소**

```mermaid
erDiagram
    APP_USER |o--o{ MEMBER : "방마다 참여"
    TRIP ||--o{ MEMBER : "참여자"
    TRIP ||--o{ ROLE : "역할 목록"
    TRIP ||--o{ STAY : "후보 숙소"
    TRIP ||--o{ COURSE_STOP : "정한 코스"
    MEMBER ||--o| SURVEY_ANSWER : "설문 1장"
    MEMBER ||--o| ASSIGNMENT : "역할 1개"
    ROLE ||--o{ ASSIGNMENT : "맡은 사람"
    MEMBER ||--o| VOTE : "1표"
    STAY ||--o{ VOTE : "받은 표"
    MEMBER ||--o| RIDE : "누구 차에 타나"
    MEMBER ||--o| CAR_MEET : "운전자가 정한 곳"
    MEMBER ||--o{ NUDGE : "받은 콕"

    APP_USER {
        bigint id PK
        varchar login_id UK "카카오 번호 또는 손님"
        boolean guest
    }
    TRIP {
        bigint id PK
        varchar invite_code UK
        varchar title
        date start_date
        date end_date
        varchar mart_name "들를 마트(없으면 빔)"
        double mart_x
        double mart_y
        bigint previous_trip_id UK "2탄이면 지난 방"
    }
    MEMBER {
        bigint id PK
        bigint trip_id FK
        bigint user_id FK "이름만 넣은 사람은 빔"
        varchar name
        boolean host
        boolean departed "나감"
        boolean kicked "방장이 뺌"
        boolean auto_talk "카톡 자동 보내기(방장)"
        boolean merged "다른 자리로 합침"
    }
    SURVEY_ANSWER {
        bigint member_id FK,UK
        boolean has_car
        boolean mobility_limited "본인과 방장만"
        enum stay_type "끌리는 숙소"
    }
    ROLE {
        bigint trip_id FK
        varchar kind
        boolean required
        int capacity
    }
    ASSIGNMENT {
        bigint member_id FK,UK
        bigint role_id FK
        bigint version "동시에 옮기면 409"
    }
    STAY {
        bigint trip_id FK
        varchar url
        int price "1박"
        int base_people "이 값에 묵는 인원"
        int extra_price "1명 추가(1박)"
        boolean chosen "최종 숙소"
        varchar memo "도착해서 쓸 메모"
    }
    VOTE {
        bigint member_id FK,UK
        bigint stay_id FK
    }
    COURSE_STOP {
        bigint trip_id FK
        int day_no "며칠째"
        enum kind "구경·점심·카페·장보기"
        varchar name
        varchar url "카카오맵"
    }
```

**장보기·돈**

```mermaid
erDiagram
    TRIP ||--o| SHOPPING_PLAN : "인원·고기 양"
    SHOPPING_PLAN ||--o{ SHOPPING_REMOVED : "뺀 기본 줄"
    TRIP ||--o{ SHOPPING_CLAIM : "맡은 줄"
    TRIP ||--o{ SHOPPING_EXTRA : "직접 더한 줄"
    TRIP ||--o{ EXPENSE : "먼저 낸 돈"
    TRIP ||--o{ PAYMENT : "보냈어요"
    TRIP ||--o| DUES : "회비"
    TRIP ||--o| SETTLE_LINK : "정산 보는 링크"
    MEMBER ||--o{ SHOPPING_CLAIM : "내가 살게"
    MEMBER ||--o{ EXPENSE : "낸 사람"
    MEMBER ||--o{ PAYMENT : "보낸·받은 사람"
    MEMBER ||--o{ DUES : "걷는 사람"

    EXPENSE {
        bigint trip_id FK
        bigint payer_id FK
        varchar kind "숙소·교통·식비·술·기타"
        int amount
        date spent_on "없던 사람은 안 나눈다"
    }
    PAYMENT {
        bigint sender_id FK
        bigint receiver_id FK
        int amount
        boolean dues "회비로 낸 돈"
    }
    DUES {
        bigint trip_id FK,UK
        bigint collector_id FK
        int amount "1인"
    }
    SHOPPING_CLAIM {
        bigint trip_id FK
        varchar item "방마다 한 줄에 한 명"
        bigint member_id FK
        int amount
    }
    SETTLE_LINK {
        bigint trip_id FK,UK
        varchar code UK
    }
```

- 여러 값을 담는 칸은 보조 표 8개로 따로 있다(`stay_amenity`, `survey_want` 등). `persistent_logins` 는 로그인 유지용이라 다른 표와 이어지지 않는다
- 나간 사람은 줄을 지우지 않고 `departed` 만 세운다. 먼저 낸 돈이 정산에 남아야 해서다
- 한 사람 한 표, 한 방 한 번 참여는 DB 유일 제약으로도 막는다
- `arrive_on`·`leave_on` 을 적은 사람은 없던 날 쓴 밥·술·기름값을 안 나눈다

### 클래스

기능마다 모양이 같다. 역할 기능을 예로 들면 이렇다. 숙소면 `StayController` → `StayService` → `StayRepository` 다.

```mermaid
classDiagram
    direction LR
    class RolePageController {
        roles() 화면
    }
    class RoleController {
        getBoard() 보드
        move() 카드 옮기기
        recommend() 추천
    }
    class TripAccess {
        requireMember()
        requireHost()
    }
    class RoleService {
        board()
        move()
        recommend()
        arrange() 저절로 나누기
    }
    class RoleScorer {
        score() 점수와 근거
    }
    class HungarianAssigner {
        assign() 가장 좋은 배정
    }
    class RoleRepository {
        <<interface>>
    }
    class AssignmentRepository {
        <<interface>>
    }
    class Assignment {
        Member member
        Role role
        Long version
    }
    class Role {
        RoleKind kind
        boolean required
        int capacity
    }
    RoleController --> TripAccess : 권한
    RoleController --> RoleService
    RoleService --> RoleScorer
    RoleService --> HungarianAssigner
    RoleService --> RoleRepository
    RoleService --> AssignmentRepository
    RoleRepository ..> Role
    AssignmentRepository ..> Assignment
    Assignment --> Role
```

### 시퀀스

**친구가 들어와서 역할이 정해지기까지**

```mermaid
sequenceDiagram
    actor F as 민지
    participant T as TripController
    participant S as SurveyController
    participant SS as SurveyService
    participant R as RoleService
    participant DB
    F->>T: POST /api/invites/{code}/guest (이름만)
    T->>DB: 손님 계정과 참여자 저장
    T-->>F: 방 번호, 로그인 쿠키
    F->>S: PUT /api/trips/1/members/2/survey
    S->>SS: save
    SS->>DB: 설문 저장
    alt 처음 쓴 설문
        SS->>R: arrange
    else 고친 설문
        SS->>R: arrangeAfterEdit
    end
    opt 두 명 넘게 답했고 여행이 안 끝났으면
        R->>DB: 손으로 옮긴 카드는 두고 역할 저장
    end
    S-->>F: 200 저장한 설문
```

**둘이 같은 카드를 옮길 때**

```mermaid
sequenceDiagram
    actor A as 민지 화면
    actor B as 도윤 화면
    participant C as RoleController
    participant S as RoleService
    participant E as TripEvents
    A->>C: PATCH .../assignments/3 (version 0)
    C->>S: move
    S-->>E: 역할이 바뀌었다
    C-->>A: 200 새 보드 (version 1)
    B->>C: PATCH .../assignments/3 (아직 version 0)
    C->>S: move
    S-->>C: version 이 다르다
    C-->>B: 409, "다른 사람이 먼저 옮겼어요"
    E-->>B: event: change, data: roles
    B->>C: GET /api/trips/1/roles
    C-->>B: 200 새 보드로 다시 그린다
```

### 상태

방은 날짜에 따라 단계가 바뀌고, 단계마다 보이는 상자가 다르다.

```mermaid
stateDiagram-v2
    direction LR
    state "준비 중" as before
    state "전날" as soon
    state "여행 중" as during
    state "다녀옴" as after
    [*] --> before : 방 만들기
    before --> soon : 출발 하루 전
    soon --> during : 출발일
    during --> after : 끝난 다음 날
    after --> before : 2탄(새 방)
    after --> [*] : 1년 뒤 지움
```

참여자 자리는 지우지 않고 상태만 바꾼다.

```mermaid
stateDiagram-v2
    direction LR
    state "참여 중" as active
    state "나감" as departed
    state "방장이 뺌" as kicked
    state "합쳐짐" as merged
    [*] --> active : 초대 링크
    active --> departed : 방 나가기
    departed --> active : 같은 링크로 다시
    active --> kicked : 빼기
    active --> merged : 같은 사람 합치기
```

### 역할 추천

`POST /api/trips/{id}/roles/recommend` 가 설문으로 역할을 처음부터 다시 짠다.

1. `RoleScorer` 가 사람 × 역할마다 점수와 근거를 낸다(차 있음 → 운전 +4, 계획형 → 총무 +2, 하고 싶은 일 +4, 운전 싫음 -5 같은 것). 근거는 보드 카드에 그대로 보인다
2. 정원이 2 이상인 역할은 칸을 그만큼 늘리고, 필수 역할의 첫 칸에 +100 을 얹어 사람이 모자라도 필수가 먼저 찬다
3. `HungarianAssigner`(헝가리안 알고리즘)가 점수 합이 가장 큰 배정을 고른다. 사람마다 "미배정" 칸이 있어 맞는 역할이 없으면 비워 둔다

방장이 누르지 않아도 설문이 두 명 모이면 `RoleService.arrange` 가 같은 셈으로 저절로 나눈다. 한 명이 답할 때마다, 누가 나갈 때마다 다시 맞춘다.

- 손으로 옮긴 카드는 그 자리를 채운 것으로 보고 건드리지 않는다
- 운전하던 사람은 차 있는 친구가 늦게 답해도 바꾸지 않는다. 운전을 피하고 싶다고 했거나 따로 출발하는 사람만 더 맞는 친구가 오면 놓아 주고, 총무처럼 꼭 필요한 역할이 비면 옮긴다. 방장이 "다시 추천받기"를 누르면 운전도 처음부터 고른다
- 회비를 걷거나 쓴 돈을 적기 시작했으면 총무는 바꾸지 않는다
- 총무는 남의 돈도 적고 지울 수 있어서 넣는 것도 빼는 것도 방장만 한다. 친구가 누르면 토스트로 까닭을 알린다
- 다 답했는데 자리가 모자라면 자리를 더해 모두 하나씩 맡긴다. 점수가 0인 카드에는 까닭으로 "한 사람에 하나씩"을 적는다
- 여행이 끝난 방은 다시 나누지 않는다

## 테스트

```bash
./gradlew test
```

API 와 화면 테스트 410개(3·7·8·15명 방을 처음부터 끝까지 도는 시나리오, 당일치기·4박·차 없음 같은 유연성, 손님 참여, 정산 셈, 방 지우기, 공유 글, 정산 받는 링크, 회비, 차 두 대, 영수증 사진 읽기, 숙소 빈 칸 AI 채우기, AI로 적기 단추, 장보기 직접 더한 줄, 같은 사람 합치기, 총무가 대신 적기, 차 없는 모임 운전 칸, 남용 상한(진행 중 방 20개·쓴 돈 300줄·모두 10억원·2탄은 다녀온 뒤·보낼 돈 남은 사람 나가기), 탈퇴, 카카오 연결 해제 웹훅, 다른 사이트 요청 막기, 설문에 맞는 숙소 추천·추가 요금, 여행 코스, 가는 길 마트, 카톡 끄기, 4MB 짜리 요청·끝없이 끄는 서버·없는 초대 코드 600번, AI 방 한도·손님 한도, 오래된 방 지우기, 운영 숫자 세기, 때맞춰 가는 카톡, 두 사람이 같은 순간에 누를 때 포함). PR 을 올리기 전에 통과해야 한다.

## 같이 작업하기

main 에서 새 가지 → PR → 리뷰 1명 → 합치기. main 은 보호돼 있어 바로 올릴 수 없다. PR 전에 `./gradlew test` 가 통과해야 한다.

코드 꼴은 수업(Spring) 그대로다.

- 컨트롤러는 화면(`XxxPageController`, 템플릿만)과 JSON(`XxxController`, `/api`)으로 나누고, 계산은 Service, DB 는 Repository
- 의존성은 `private final` 필드 + 생성자. 필드 `@Autowired` 는 시험 클래스에서만
- 요청·응답 그릇은 record(`XxxDto`). 엔티티에 `@Setter` 를 열지 않고 바꿀 칸만 메서드로
- 메서드 위에 부르는 예 한 줄(`// PUT: /api/trips/1/votes/2  { "stayId": 3 }`), 저장소 메서드 위에 만들어지는 SQL 한 줄. 주석은 왜만
- 사용자 값은 `th:text`, jQuery `.text()` 로만 넣는다(`th:utext`·`.html(값)` 금지)
- 읽기 쉽게: 한 줄 120자, 메서드 50줄, 들여쓰기 4단계, 인자 4개까지, 한 글자 이름은 `i`·`j`·`e` 만
- 시험 메서드 이름은 한글 문장(`void 나갔다가_초대_링크로_다시_오면_돌아온다()`)
- 새 라이브러리는 팀에 먼저 묻는다

## 카카오 로그인 켜기 (키가 있는 사람만)

키가 없으면 로그인을 할 수 없다. 시험은 키 없이 `TestLogin` 으로 돈다.

1. 저장소 맨 위 폴더에 `secrets.properties` 를 만든다. git 에 안 올라간다. 값은 팀장에게 따로 받는다

   ```properties
   KAKAO_CLIENT_ID=REST API 키
   KAKAO_CLIENT_SECRET=클라이언트 시크릿
   ```

2. 서버를 다시 켜면 로그인 화면에 카카오 버튼이 나온다

역할 보드의 교통비 계산도 같은 `KAKAO_CLIENT_ID`(REST API 키)로 카카오 지도·길찾기를 부른다. 콘솔에서 카카오맵을 켜야 한다.
기름값은 오피넷 키가 있으면 그날 전국 평균, 없으면 어림값(1,700원/L)이다.

```properties
OPINET_KEY=오피넷 오픈 API 키
```

물어보기, AI 여행 유형, 영수증 사진 읽기, 숙소 빈 칸 채우기는 Claude API 키가 있을 때만 켜진다. 없으면 물어보기 창은 안내만 나오고 "AI로 적기" 단추는 안 보이며, 유형은 설문 규칙 9가지로 나온다.
키는 [Claude Console](https://platform.claude.com) 에서 만든다. 질문과 방 정보가 미국(Anthropic)으로 가서 `/privacy` 의 "밖으로 보내는 것"에 적어 두었다. 보내는 것이 바뀌면 그 화면도 고친다.

```properties
ANTHROPIC_API_KEY=Claude API 키
```

카카오 개발자 콘솔의 Redirect URI 는 `http://localhost:8080/login/oauth2/code/kakao` 다.
배포할 때는 `{배포 주소}/login/oauth2/code/kakao` 를 하나 더 넣는다.
### 카톡 보내기 켜기

회사 채널이 보내는 알림톡은 사업자 등록이 있어야 해서, 로그인한 본인 이름으로 가는 "친구에게 메시지 보내기"를 쓴다. 심사 전에는 앱 멤버끼리만 된다.

1. 카카오 콘솔 [앱] > [멤버]에 같이 쓸 사람을 카카오계정 이메일로 초대하고, 받은 사람이 메일에서 수락한다
2. [카카오 로그인] > [동의항목]에서 "카카오 서비스 내 친구목록"(`friends`)과 "카카오톡 메시지 전송"(`talk_message`)을 "이용 중 동의"로 바꾼다. 처음 로그인에서는 묻지 않고 카톡을 켤 때만 묻는다
3. [앱] > [제품 링크 관리]의 웹 도메인에 서버 주소를 넣는다. 없으면 카톡의 단추가 안 열린다
4. 서버 환경 변수에 `KAKAO_TALK=true` 를 넣고 다시 띄운다
5. 보내는 사람과 받는 사람 모두 방 화면 이름 메뉴에서 "카톡으로 알림 받기"를 한 번 누르고 동의한다. 서로 카톡 친구여야 한다

동의 값은 서버 메모리에만 둔다. 6시간마다 끝나는 토큰은 저절로 새로 받지만, 서버를 다시 켜거나 두 달이 지나면 보내는 사람만 한 번 더 누른다. 카톡 자동 보내기를 켜 둔 방장에게는 개요에 "카톡 자동 다시 켜기"가 뜬다.

카카오 콘솔의 개인정보처리방침 칸에는 `{배포 주소}/privacy` 를 넣는다.

## 배포

`SPRING_PROFILES_ACTIVE=prod` 로 띄우면 `application-prod.yaml` 이 덮인다. DB 주소가 없으면 뜨지 않는다(메모리 H2 로 몰래 뜨면 끌 때 방이 다 사라져서).

| 환경 변수 | 값 |
|---|---|
| `DB_URL` · `DB_USER` · `DB_PASSWORD` | PostgreSQL 주소와 계정 (`jdbc:postgresql://호스트:5432/tripmate`) |
| `DDL_AUTO` | 기본 `validate`(표 검사만). 빈 DB 에 처음 올릴 때만 `update` 로 한 번 띄운다. 그 뒤 더한 칸은 `schema-postgres.sql` 이 뜰 때마다 먼저 더해서(`ADD COLUMN IF NOT EXISTS`) 손댈 것이 없다 |
| `KAKAO_CLIENT_ID` · `KAKAO_CLIENT_SECRET` | 카카오 로그인·지도·길찾기 |
| `KAKAO_JS_KEY` | 차·모이는 곳·숙소·장보기 화면의 카카오 지도. 콘솔 [앱] > [플랫폼 키]의 JavaScript 키이고, 그 키의 JavaScript SDK 도메인에 서버 주소를 넣고 [카카오맵] 사용 설정을 켜야 한다. 없으면 차 상자는 선 그림, 나머지는 목록만 나온다 |
| `KAKAO_ADMIN_KEY` | 카카오 콘솔 [앱] > [어드민 키]의 대표 어드민 키. 콘솔 [앱] > [웹훅] > [연결 해제 웹훅]에 `{서버 주소}/kakao/unlink` 를 넣으면, 카카오 쪽에서 연결을 끊은 사람을 우리도 지운다. 없으면 웹훅이 꺼진다 |
| `KAKAO_TALK` | `true` 면 카톡으로 바로 보내기가 켜진다(기본 `false`). 먼저 아래 "카톡 보내기 켜기"를 끝낸다 |
| `SITE_URL` | 저절로 가는 카톡의 단추가 여는 서버 주소. 없으면 지금 배포 주소 |
| `TRIPMATE_REMEMBER_KEY` | 로그인 기억 쿠키 서명 값. 아무 긴 글자. 없으면 켤 때마다 바뀐다 |
| `OPINET_KEY` · `ANTHROPIC_API_KEY` | 있으면 켜진다 |
| `AI_DAILY_TOKENS` | 서버 전체가 하루(한국 시각)에 AI 에 쓸 토큰. 기본 1000000, 넘으면 다음 날까지 AI 기능이 429 로 쉰다 |
| `AI_MODEL` | 기본 `claude-opus-5-5`. 비용을 줄이려면 `claude-sonnet-5-5` 나 `claude-haiku-5-5` |

prod 에서는 쿠키가 https 로만 가고(`secure`), 앞단 프록시의 `X-Forwarded-*` 를 믿어 카카오 redirect-uri 가 https 로 나온다. H2 화면은 꺼진다.
매일 새벽 4시 30분 로그에 운영 숫자 한 줄이 남는다(`방 120 · 설문 610/780(78%) · 정산 28/40(70%) · 2탄 6`). 들어온 사람 중 설문 끝낸 비율, 끝난 방 중 먼저 낸 돈을 적은 방 비율, 2탄 방 수다. 방·사람 수만 세고 이름은 남기지 않는다.
서버 한 대 기준이다. 실시간(SSE) 연결 목록과 손님 참여 횟수 셈이 서버 메모리에 있어서, 여러 대로 늘리면 Redis 같은 것으로 옮겨야 한다.

### Railway 에 올리기

설정 파일을 따로 두지 않고 Railway 화면에서 정한다. 짓기는 Railway(Railpack)가 Gradle 로 알아서 하지만, 띄우는 명령은 하위 폴더(`*/build/libs`)에서 jar 를 찾아서 이 저장소에서는 못 찾는다. 그래서 띄우는 명령만 직접 넣는다(4번).

1. New Project → Deploy from GitHub repo 로 이 저장소를 고른다. 지역은 싱가포르(아시아)
2. 같은 프로젝트에 + New → Database → PostgreSQL 을 더한다
3. 앱 서비스의 Variables 에 넣는다. `${{Postgres.…}}` 는 Railway 가 DB 값으로 바꿔 준다

| 변수 | 값 |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `DB_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}` |
| `DB_USER` · `DB_PASSWORD` | `${{Postgres.PGUSER}}` · `${{Postgres.PGPASSWORD}}` |
| `DDL_AUTO` | 처음 한 번만 `update`, 표가 생기면 지운다 |
| `JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=75` (메모리 상한 안에서 힙을 잡게) |
| `AI_MODEL` | 공개 시험 동안은 `claude-sonnet-5-5` 로 AI 비용을 줄인다 |
| 나머지 | 위 표의 카카오·쿠키 서명·AI 키. 값은 화면에 직접 붙여 넣는다 |

이름은 손으로 친다. 2026-12-16 처음 올릴 때 이름을 붙여 넣다 끝에 탭 글자가 딸려 와서, 화면에는 같아 보이는데 짓기가 `secret KAKAO_CLIENT_SECRET not found` 로 멈췄다.

4. Settings → Deploy → Custom Start Command 에 `java -jar build/libs/tripmate-0.0.1-SNAPSHOT.jar` 를 넣는다. 안 넣으면 java 사용법만 찍고 Crashed 가 된다
5. Settings → Networking → Generate Domain 으로 `https://….up.railway.app` 주소를 받는다. 앱이 8080 에 뜨므로 포트는 8080
6. 카카오 콘솔에 `{주소}/login/oauth2/code/kakao`(리다이렉트 URI)와 `{주소}`(사이트 도메인), `{주소}/privacy`(개인정보처리방침)를 더한다
7. Replicas 는 1 로 둔다(위 "서버 한 대 기준")

main 에 머지하면 Railway 가 다시 짓고 올린다.
