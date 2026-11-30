package io.github.luckyguys2.blockdead.api;

import java.util.List;
import org.bukkit.command.CommandSender;

/** 서버를 끄지 않고 갈아 끼우는 게임 모듈. 모든 메서드는 서버 메인 스레드에서 불린다. */
public interface GameModule {

    /** 모듈을 켠다. 이벤트와 작업은 반드시 context 를 통해 등록해야 내릴 때 정리된다. */
    void enable(ModuleContext context) throws Exception;

    /** 모듈을 끈다. context 로 등록한 것은 로더가 알아서 치운다. */
    void disable() throws Exception;

    /** /bd reload: 설정과 문구를 다시 읽는다. */
    void reload() throws Exception;

    /** 로더가 모르는 /bd 하위 명령어를 처리한다. 권한 확인도 모듈이 한다. 처리했으면 true. */
    boolean command(CommandSender sender, String[] args) throws Exception;

    /** 탭 자동완성. args 의 마지막 칸에 올 수 있는 후보를 돌려준다. */
    List<String> complete(CommandSender sender, String[] args);

    /** 경기 중이면 업데이트를 경기 뒤로 미룬다. */
    boolean isMatchRunning();
}
