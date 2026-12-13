package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 防御面板精细拆分结果：动前防御、动前受击防御、动后保底防御与极限多动后防御。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DefenseBreakdownVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 动前防御（行动前显示面板：不含攻击时后置被动、不含受击时后置被动、不含本回合新必杀加防；含跨回合已有叠防）。
     **/
    private PanelSideResultVO preAction;

    /**
     * 动前受击防御（1 号位行动前挨打：在动前防御基础上叠加「受到攻击时」立即生效的后置被动）。
     **/
    private PanelSideResultVO preActionOnHit;

    /**
     * 动后防御 · 保底/通常（叠加攻击时后置被动 + 本回合保底必中必杀次数带来的防御提升）。
     **/
    private PanelSideResultVO postActionGuaranteed;

    /**
     * 动后防御 · 极限多动后（叠加攻击时后置被动 + 极限一回合全部必杀次数带来的防御提升；若开启含主动技 Buff 则一并计入）。
     **/
    private PanelSideResultVO postActionMax;

    /**
     * 保底/通常动后对应的本回合必杀次数。
     **/
    private Integer guaranteedSuperCount;

    /**
     * 极限多动后对应的本回合必杀次数。
     **/
    private Integer maxSuperCount;
}
